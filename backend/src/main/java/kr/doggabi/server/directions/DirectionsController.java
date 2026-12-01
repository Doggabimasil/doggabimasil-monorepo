package kr.doggabi.server.directions;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.function.Function;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import kr.doggabi.server.common.ApiException;

@RestController
public class DirectionsController {
    private static final int MAX_ADDRESS_MATCHES = 8;
    private static final int PLACE_CANDIDATES = 15;
    private static final int MAX_PROVIDER_BYTES = 4_000_000;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    // Official visitor guide points, also used by Android's SiteVisitLocation.
    // These are fallbacks for provisional sites and are not verified entrances.
    private static final Map<String, KakaoRouteReader.Point> GUIDE_POINTS = Map.of(
            "JEONGNEUNG", new KakaoRouteReader.Point(37.602178717850805, 127.0056565434175),
            "UIREUNG", new KakaoRouteReader.Point(37.603579631619034, 127.05702513975632),
            "SIMWOOJANG", new KakaoRouteReader.Point(37.5936232, 126.9916978923));

    public record Query(String siteId, String mode, Double lat, Double lng, Boolean compare) {
        public Query(String siteId, String mode, Double lat, Double lng) { this(siteId, mode, lat, lng, false); }
    }
    public record Result(List<KakaoRouteReader.Route> routes) { }
    public record WalkingConnection(String siteId, Coordinates from, Coordinates to) { }
    public record Coordinates(Double lat, Double lng) { }
    public record AddressQuery(String address, Double lat, Double lng) { }
    public record AddressResult(List<AddressMatch> matches) { }
    public record AddressMatch(String address, String detail, double lat, double lng) { }

    private static final Pattern EXIT = Pattern.compile("(\\d+(?:-\\d+)?)\\s*번\\s*출구");
    private static final Pattern LINE = Pattern.compile("(\\d+)\\s*호선");
    private static final Pattern ADDRESS = Pattern.compile("(?:[로길읍면동리]\\s*\\d+(?:-\\d+)?|[시군구읍면동리])$");

    private static final Pattern UNIVERSITY_NAME = Pattern.compile("대학교(?:\\s+\\S*캠퍼스)?$");

    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;
    private final String key;
    private final RestClient kakao, naver;
    private final String naverId, naverSecret;
    private final Budget drivingBudget = new Budget(30);
    // One transit lookup can add up to four walking lookups for boarding, transfers and arrival.
    private final Budget walkBudget = new Budget(60);
    private final Budget transitBudget = new Budget(30);
    // 장소·주소 검색은 카카오 무료 제공량이 하루 10만 건씩이다. 검색 한 번이 카카오 호출 최대 3건이므로 2만 번까지 받는다.
    private final Budget addressBudget = new Budget(120, 20_000);

    public DirectionsController(JdbcTemplate jdbc, JsonMapper mapper,
                                @Value("${KAKAO_MAP_REST_API_KEY:}") String key,
                                @Value("${NAVER_DIRECTIONS_CLIENT_ID:}") String naverId,
                                @Value("${NAVER_DIRECTIONS_CLIENT_SECRET:}") String naverSecret) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.key = key.trim();
        this.naverId = naverId.trim();
        this.naverSecret = naverSecret.trim();
        SimpleClientHttpRequestFactory transport = new SimpleClientHttpRequestFactory() {
            @Override
            protected void prepareConnection(HttpURLConnection connection, String method) throws IOException {
                super.prepareConnection(connection, method);
                connection.setInstanceFollowRedirects(false);
            }
        };
        transport.setConnectTimeout(4_000);
        transport.setReadTimeout(8_000);
        this.kakao = RestClient.builder().baseUrl("https://dapi.kakao.com")
                .requestFactory(transport).build();
        this.naver = RestClient.builder().baseUrl("https://maps.apigw.ntruss.com")
                .requestFactory(transport).build();
    }

    @PostMapping("/api/v1/directions")
    public ResponseEntity<Result> lookup(@RequestBody Query query) {
        boolean driving = "drive".equals(query.mode());
        if (query.siteId() == null || !GUIDE_POINTS.containsKey(query.siteId())
                || !(driving || "walk".equals(query.mode()) || "transit".equals(query.mode()))
                || !valid(query.lat(), 90) || !valid(query.lng(), 180)) {
            throw error(HttpStatus.BAD_REQUEST, "DIRECTIONS_INVALID");
        }
        KakaoRouteReader.Point end = destination(query.siteId());
        if (query.lat() == end.lat() && query.lng() == end.lng()) {
            throw error(HttpStatus.UNPROCESSABLE_ENTITY, "DIRECTIONS_SAME_LOCATION");
        }
        if (driving) return drivingRoute(query, end);
        if (key.isEmpty()) throw error(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTIONS_UNAVAILABLE");
        boolean transit = "transit".equals(query.mode());
        (transit ? transitBudget : walkBudget).take();
        JsonNode provider = fetch(uri -> uri.path(transit ? "/v2/routing/publictraffic" : "/v2/routing/walk")
                .queryParam("start_x", query.lng()).queryParam("start_y", query.lat())
                .queryParam("end_x", end.lng()).queryParam("end_y", end.lat()).build());
        try {
            var routes = KakaoRouteReader.read(provider, transit);
            if (!transit && Boolean.TRUE.equals(query.compare())) routes = compareWalking(query, end, routes);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Result(routes));
        } catch (IllegalArgumentException invalid) {
            throw error(HttpStatus.BAD_GATEWAY, "DIRECTIONS_PROVIDER");
        }
    }

    private List<KakaoRouteReader.Route> compareWalking(Query query, KakaoRouteReader.Point end,
                                                        List<KakaoRouteReader.Route> broad) {
        List<KakaoRouteReader.Route> shortest;
        try {
            walkBudget.take();
            JsonNode response = fetch(uri -> uri.path("/v2/routing/walk").queryParam("route_mode", "SHORTEST")
                    .queryParam("start_x", query.lng()).queryParam("start_y", query.lat())
                    .queryParam("end_x", end.lng()).queryParam("end_y", end.lat()).build());
            shortest = KakaoRouteReader.read(response, false);
        } catch (ApiException | IllegalArgumentException unavailable) {
            if (broad.isEmpty()) throw unavailable;
            shortest = List.of();
        }
        if (shortest.isEmpty()) return broad.stream().map(route -> route.labeled(List.of("BROAD"))).toList();
        var candidate = shortest.get(0);
        if (broad.isEmpty()) return List.of(candidate.labeled(List.of("FASTEST")));
        var mainRoad = broad.get(0);
        if (candidate.durationSeconds() <= mainRoad.durationSeconds() && !candidate.steps().equals(mainRoad.steps())) {
            return List.of(candidate.labeled(List.of("FASTEST")), mainRoad.labeled(List.of("BROAD")));
        }
        return List.of(mainRoad.labeled(List.of("FASTEST", "BROAD")));
    }

    private ResponseEntity<Result> drivingRoute(Query query, KakaoRouteReader.Point end) {
        if (naverId.isEmpty() || naverSecret.isEmpty()) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTIONS_UNAVAILABLE");
        }
        drivingBudget.take();
        JsonNode provider = fetch(naver.get().uri(uri -> uri.path("/map-direction/v1/driving")
                        .queryParam("start", query.lng() + "," + query.lat())
                        .queryParam("goal", end.lng() + "," + end.lat())
                        .queryParam("option", "traoptimal").build())
                .header("x-ncp-apigw-api-key-id", naverId)
                .header("x-ncp-apigw-api-key", naverSecret));
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .body(new Result(NaverDrivingRouteReader.read(provider)));
        } catch (IllegalArgumentException invalid) {
            throw error(HttpStatus.BAD_GATEWAY, "DIRECTIONS_PROVIDER");
        }
    }

    @PostMapping("/api/v1/directions/walking-connection")
    public ResponseEntity<Result> walkingConnection(@RequestBody WalkingConnection query) {
        Coordinates from = query.from();
        Coordinates to = query.to();
        if (query.siteId() == null || !GUIDE_POINTS.containsKey(query.siteId())
                || !validConnectionPoint(from) || !validConnectionPoint(to)
                || Math.abs(from.lat() - to.lat()) > 0.08 || Math.abs(from.lng() - to.lng()) > 0.10) {
            throw error(HttpStatus.BAD_REQUEST, "DIRECTIONS_INVALID");
        }
        if (key.isEmpty()) throw error(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTIONS_UNAVAILABLE");
        walkBudget.take();
        JsonNode provider = fetch(uri -> uri.path("/v2/routing/walk")
                .queryParam("start_x", from.lng()).queryParam("start_y", from.lat())
                .queryParam("end_x", to.lng()).queryParam("end_y", to.lat()).build());
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .body(new Result(KakaoRouteReader.read(provider, false)));
        } catch (IllegalArgumentException invalid) {
            throw error(HttpStatus.BAD_GATEWAY, "DIRECTIONS_PROVIDER");
        }
    }

    private static boolean validConnectionPoint(Coordinates point) {
        return point != null && valid(point.lat(), 90) && valid(point.lng(), 180);
    }

    @PostMapping("/api/v1/directions/addresses")
    public ResponseEntity<AddressResult> searchAddresses(@RequestBody AddressQuery query) {
        String address = query.address() == null ? "" : query.address().strip();
        if (address.length() < 2 || address.length() > 160 || address.codePoints().anyMatch(Character::isISOControl)) {
            throw error(HttpStatus.BAD_REQUEST, "ADDRESS_INVALID");
        }
        Coordinates origin = null;
        if (query.lat() != null || query.lng() != null) {
            if (!valid(query.lat(), 90) || !valid(query.lng(), 180)) {
                throw error(HttpStatus.BAD_REQUEST, "ADDRESS_INVALID");
            }
            origin = new Coordinates(query.lat(), query.lng());
        }
        if (key.isEmpty()) throw error(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTIONS_UNAVAILABLE");
        addressBudget.take();
        List<AddressMatch> matches = searchOrigins(address, origin);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new AddressResult(matches));
    }

    private List<AddressMatch> searchOrigins(String query, Coordinates origin) {
        var exit = EXIT.matcher(query);
        if (exit.find()) {
            String normalized = LINE.matcher(query).replaceAll("").replaceAll("\\s+", " ").strip();
            String compact = EXIT.matcher(normalized).replaceAll("$1번출구");
            String spaced = EXIT.matcher(normalized).replaceAll("$1번 출구");
            for (String keyword : List.of(query, compact, spaced).stream().distinct().toList()) {
                List<AddressMatch> matches = findExits(keyword, query, origin);
                if (!matches.isEmpty()) return nearestFirst(matches, origin);
            }
            return List.of();
        }
        boolean addressFirst = ADDRESS.matcher(query).find();
        if (addressFirst) {
            List<AddressMatch> addresses = lookupOrigins(query, false, null);
            if (!addresses.isEmpty()) return nearestFirst(addresses, origin);
        }
        List<AddressMatch> places = lookupPlaceCandidates(query, origin);
        if (!places.isEmpty()) return relevantFirst(places, query, origin);
        return addressFirst ? List.of() : nearestFirst(lookupOrigins(query, false, null), origin);
    }

    private List<AddressMatch> lookupPlaceCandidates(String query, Coordinates origin) {
        List<AddressMatch> relevant = lookupOrigins(query, true, null);
        if (origin == null) return relevant;

        List<AddressMatch> nearby;
        try {
            nearby = lookupOrigins(query, true, origin);
        } catch (ApiException unavailable) {
            if (relevant.isEmpty()) throw unavailable;
            return relevant;
        }
        var candidates = new LinkedHashSet<>(relevant);
        candidates.addAll(nearby);
        return List.copyOf(candidates);
    }

    private List<AddressMatch> findExits(String keyword, String requested, Coordinates origin) {
        return lookupOrigins(keyword, true, origin).stream()
                .filter(match -> matchesExit(match.address(), requested)).limit(MAX_ADDRESS_MATCHES).toList();
    }

    static boolean matchesExit(String placeName, String requested) {
        var requestedExit = EXIT.matcher(requested);
        var foundExit = EXIT.matcher(placeName);
        if (!requestedExit.find() || !foundExit.find() || !requestedExit.group(1).equals(foundExit.group(1))) return false;

        var requestedLine = LINE.matcher(requested);
        var foundLine = LINE.matcher(placeName);
        if (requestedLine.find() && foundLine.find() && !requestedLine.group(1).equals(foundLine.group(1))) return false;

        String stationQuery = LINE.matcher(requested.substring(0, requestedExit.start())).replaceAll("")
                .replaceAll("\\s+", "");
        return !stationQuery.isEmpty() && placeName.replaceAll("\\s+", "").contains(stationQuery);
    }

    private List<AddressMatch> lookupOrigins(String query, boolean places, Coordinates origin) {
        String path = places ? "/v2/local/search/keyword.json" : "/v2/local/search/address.json";
        JsonNode provider = fetch(uri -> {
            uri.path(path).queryParam("query", "{query}");
            if (places && origin == null) {
                uri.queryParam("size", PLACE_CANDIDATES).queryParam("sort", "accuracy");
            } else {
                uri.queryParam("size", MAX_ADDRESS_MATCHES);
                if (places) {
                    uri.queryParam("x", origin.lng()).queryParam("y", origin.lat()).queryParam("sort", "distance");
                }
            }
            return uri.build(query);
        });
        return places ? readOrigins(provider, true) : readAddresses(provider);
    }

    static List<AddressMatch> relevantFirst(List<AddressMatch> matches, String query, Coordinates origin) {
        String name = compactName(query);
        List<AddressMatch> exact = new ArrayList<>();
        List<AddressMatch> aliases = new ArrayList<>();
        List<AddressMatch> others = new ArrayList<>();
        for (AddressMatch match : matches) {
            if (compactName(match.address()).equals(name)) {
                exact.add(match);
            } else if (compactName(UNIVERSITY_NAME.matcher(match.address()).replaceFirst("대")).equals(name)) {
                aliases.add(match);
            } else {
                others.add(match);
            }
        }
        List<AddressMatch> ranked = new ArrayList<>(matches.size());
        ranked.addAll(nearestFirst(exact, origin));
        ranked.addAll(nearestFirst(aliases, origin));
        ranked.addAll(others);
        return ranked.stream().limit(MAX_ADDRESS_MATCHES).toList();
    }

    private static String compactName(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    static List<AddressMatch> nearestFirst(List<AddressMatch> matches, Coordinates origin) {
        if (origin == null) return matches;
        double latitude = Math.toRadians(origin.lat());
        double longitude = Math.toRadians(origin.lng());
        return matches.stream().sorted(Comparator.comparingDouble(match -> {
            double candidateLat = Math.toRadians(match.lat());
            double halfLat = Math.sin((candidateLat - latitude) / 2);
            double halfLng = Math.sin((Math.toRadians(match.lng()) - longitude) / 2);
            return halfLat * halfLat + Math.cos(latitude) * Math.cos(candidateLat) * halfLng * halfLng;
        })).toList();
    }

    static List<AddressMatch> readAddresses(JsonNode provider) {
        return readOrigins(provider, false);
    }

    static List<AddressMatch> readOrigins(JsonNode provider, boolean places) {
        JsonNode documents = provider.path("documents");
        if (!documents.isArray()) throw error(HttpStatus.BAD_GATEWAY, "DIRECTIONS_PROVIDER");
        List<AddressMatch> matches = new ArrayList<>();
        for (JsonNode document : documents) {
            String address = document.path("address_name").asText("").strip();
            String name = places ? document.path("place_name").asText("").strip() : address;
            String road = document.path("road_address_name").asText("").strip();
            String detail = road.isEmpty() ? address : road;
            double lat = document.path("y").asDouble(Double.NaN);
            double lng = document.path("x").asDouble(Double.NaN);
            if (!name.isEmpty() && valid(lat, 90) && valid(lng, 180)) {
                matches.add(new AddressMatch(name, name.equals(detail) || !places ? "" : detail, lat, lng));
            }
        }
        return matches;
    }

    private JsonNode fetch(Function<UriBuilder, URI> target) {
        return fetch(kakao.get().uri(target).header("Authorization", "KakaoAK " + key));
    }

    private JsonNode fetch(RestClient.RequestHeadersSpec<?> call) {
        try {
            return call.exchange((request, response) -> {
                if (response.getStatusCode().value() == 429) {
                    throw error(HttpStatus.TOO_MANY_REQUESTS, "DIRECTIONS_LIMIT");
                }
                byte[] body = response.getBody().readNBytes(MAX_PROVIDER_BYTES + 1);
                if (body.length > MAX_PROVIDER_BYTES) throw new IOException("Route response too large");
                JsonNode decoded = mapper.readTree(body);
                if (!response.getStatusCode().is2xxSuccessful()) {
                    if (decoded != null && decoded.path("code").asInt() == -10) {
                        throw error(HttpStatus.TOO_MANY_REQUESTS, "DIRECTIONS_LIMIT");
                    }
                    throw error(HttpStatus.BAD_GATEWAY, "DIRECTIONS_PROVIDER");
                }
                if (decoded == null || !decoded.isObject()) throw new IOException("Invalid route response");
                return decoded;
            });
        } catch (RestClientException | IllegalArgumentException | tools.jackson.core.JacksonException error) {
            // Do not expose upstream URLs, addresses, coordinates, response bodies or credentials.
            throw error(HttpStatus.BAD_GATEWAY, "DIRECTIONS_PROVIDER");
        }
    }

    private KakaoRouteReader.Point destination(String siteId) {
        List<KakaoRouteReader.Point> verified = jdbc.query("""
                SELECT lat, lng FROM sites WHERE site_id = ? AND coordinate_status = 'VERIFIED'
                """, (row, index) -> new KakaoRouteReader.Point(row.getDouble(1), row.getDouble(2)), siteId);
        return verified.isEmpty() ? GUIDE_POINTS.get(siteId) : verified.get(0);
    }

    private static boolean valid(Double value, int bound) {
        return value != null && Math.abs(value) <= bound;
    }

    private static ApiException error(HttpStatus status, String code) {
        return new ApiException(status, code, "경로를 조회할 수 없어요.");
    }

    // Protect the provider quota on a single server. Provider limits still apply across restarts.
    private static final class Budget {
        private LocalDate date;
        private long minute;
        private final int perMinute, perDay;
        private int dayCount, minuteCount;

        // 도보·대중교통 무료 제공량은 하루 1,000건이라 기본 일 한도는 그 아래로 둔다.
        Budget(int perMinute) { this(perMinute, 950); }

        Budget(int perMinute, int perDay) {
            this.perMinute = perMinute;
            this.perDay = perDay;
        }

        synchronized void take() {
            Instant now = Instant.now();
            LocalDate today = now.atZone(SEOUL).toLocalDate();
            long currentMinute = now.getEpochSecond() / 60;
            if (!today.equals(date)) { date = today; dayCount = 0; }
            if (minute != currentMinute) { minute = currentMinute; minuteCount = 0; }
            if (minuteCount >= perMinute || dayCount >= perDay) {
                throw error(HttpStatus.TOO_MANY_REQUESTS, "DIRECTIONS_LIMIT");
            }
            minuteCount++;
            dayCount++;
        }
    }
}
