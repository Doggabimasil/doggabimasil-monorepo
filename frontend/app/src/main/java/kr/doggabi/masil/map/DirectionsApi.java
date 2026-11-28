package kr.doggabi.masil.map;

import com.naver.maps.geometry.LatLng;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.chat.QuestionEndpoint;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

final class DirectionsApi {
    private static final int MAX_BYTES = 4_000_000;
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build();
    private static final MediaType JSON = MediaType.get("application/json");

    record Vehicle(String name, String type) { }

    record Step(String type, String guidance, List<LatLng> points, String vehicleName, String vehicleType, int durationSeconds, int stopCount, List<String> stopNames, int maneuverType, List<LatLng> intermediateStops, List<Vehicle> vehicles) {
        Step(String type, String guidance, List<LatLng> points, String vehicleName, String vehicleType,
             int durationSeconds, int stopCount, List<String> stopNames, int maneuverType) {
            this(type, guidance, points, vehicleName, vehicleType, durationSeconds, stopCount, stopNames, maneuverType, List.of(), List.of());
        }
    }
    record Route(String type, int meters, int seconds, int transfers, List<Step> steps, List<String> labels) {
        Route(String type, int meters, int seconds, int transfers, List<Step> steps) {
            this(type, meters, seconds, transfers, steps, List.of());
        }
    }

    record AddressMatch(String address, String detail, LatLng position) { }

    private final HttpUrl url;

    DirectionsApi() {
        String base = BuildConfig.API_BASE_URL;
        url = QuestionEndpoint.allowed(base, BuildConfig.DEBUG)
                ? HttpUrl.get(base).resolve("/api/v1/directions") : null;
    }

    boolean configured() { return url != null; }

    Call load(String siteId, DirectionsMode mode, double lat, double lng,
              BiConsumer<List<Route>, Integer> complete) {
        return load(siteId, mode, lat, lng, false, complete);
    }

    Call load(String siteId, DirectionsMode mode, double lat, double lng, boolean compare,
              BiConsumer<List<Route>, Integer> complete) {
        JSONObject request = new JSONObject();
        try {
            request.put("compare", compare);
            String routeMode = switch (mode) {
                case WALK -> "walk";
                case DRIVE -> "drive";
                case TRANSIT -> "transit";
            };
            request.put("siteId", siteId).put("mode", routeMode).put("lat", lat).put("lng", lng);
        } catch (JSONException invalid) {
            throw new IllegalArgumentException("Invalid origin", invalid);
        }
        return post(url, request, DirectionsApi::parse, complete);
    }

    Call loadWalkingConnection(String siteId, LatLng from, LatLng to,
                               BiConsumer<List<Route>, Integer> complete) {
        JSONObject request = new JSONObject();
        try {
            request.put("siteId", siteId);
            request.put("from", new JSONObject().put("lat", from.latitude).put("lng", from.longitude));
            request.put("to", new JSONObject().put("lat", to.latitude).put("lng", to.longitude));
        } catch (JSONException invalid) {
            throw new IllegalArgumentException("Invalid walking connection", invalid);
        }
        return post(url.newBuilder().addPathSegment("walking-connection").build(), request, DirectionsApi::parse, complete);
    }

    Call searchAddress(String address, LatLng near, BiConsumer<List<AddressMatch>, Integer> complete) {
        JSONObject request = new JSONObject();
        try {
            request.put("address", address);
            if (near != null) request.put("lat", near.latitude).put("lng", near.longitude);
        } catch (JSONException invalid) {
            throw new IllegalArgumentException("Invalid address", invalid);
        }
        return post(url.newBuilder().addPathSegment("addresses").build(), request, response -> {
            List<AddressMatch> matches = new ArrayList<>();
            JSONArray items = response.getJSONArray("matches");
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                matches.add(new AddressMatch(item.getString("address"), item.optString("detail", ""), point(item)));
            }
            return matches;
        }, complete);
    }

    private interface Parser<T> {
        List<T> parse(JSONObject response) throws JSONException;
    }

    private <T> Call post(HttpUrl target, JSONObject request, Parser<T> parser,
                          BiConsumer<List<T>, Integer> complete) {
        Call call = CLIENT.newCall(new Request.Builder().url(target)
                .post(RequestBody.create(request.toString(), JSON)).build());
        call.enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException error) {
                complete.accept(List.of(), 0);
            }

            @Override public void onResponse(Call call, Response response) {
                try (Response closed = response) {
                    if (!closed.isSuccessful()) {
                        complete.accept(List.of(), closed.code());
                        return;
                    }
                    ResponseBody body = closed.body();
                    if (body == null || body.source().request(MAX_BYTES + 1)) throw new IOException("Invalid route body");
                    complete.accept(parser.parse(new JSONObject(body.string())), 200);
                } catch (IOException | JSONException invalid) {
                    complete.accept(List.of(), 0);
                }
            }
        });
        return call;
    }

    private static LatLng point(JSONObject point) throws JSONException {
        double lat = point.getDouble("lat");
        double lng = point.getDouble("lng");
        if (!(Math.abs(lat) <= 90 && Math.abs(lng) <= 180)) throw new JSONException("Invalid point");
        return new LatLng(lat, lng);
    }

    private static List<Route> parse(JSONObject response) throws JSONException {
        List<Route> routes = new ArrayList<>();
        JSONArray items = response.getJSONArray("routes");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            JSONArray entries = item.getJSONArray("steps");
            List<Step> steps = new ArrayList<>();
            for (int j = 0; j < entries.length(); j++) {
                JSONObject entry = entries.getJSONObject(j);
                JSONArray coordinates = entry.getJSONArray("points");
                List<LatLng> points = new ArrayList<>();
                for (int k = 0; k < coordinates.length(); k++) {
                    points.add(point(coordinates.getJSONObject(k)));
                }
                JSONArray stops = entry.optJSONArray("stopNames");
                List<String> stopNames = new ArrayList<>();
                if (stops != null) {
                    for (int k = 0; k < stops.length(); k++) stopNames.add(stops.optString(k, ""));
                }
                List<LatLng> intermediate = new ArrayList<>();
                JSONArray locations = entry.optJSONArray("intermediateStops");
                if (locations != null) {
                    for (int k = 0; k < locations.length(); k++) intermediate.add(point(locations.getJSONObject(k)));
                }
                List<Vehicle> vehicles = new ArrayList<>();
                JSONArray options = entry.optJSONArray("vehicles");
                if (options != null) {
                    for (int k = 0; k < options.length(); k++) {
                        JSONObject vehicle = options.optJSONObject(k);
                        if (vehicle == null) continue;
                        String name = vehicle.optString("name", "").trim();
                        if (!name.isEmpty()) vehicles.add(new Vehicle(name, vehicle.optString("type", "").trim()));
                    }
                }
                steps.add(new Step(entry.getString("type"), entry.getString("guidance"), points,
                        entry.optString("vehicleName", ""), entry.optString("vehicleType", ""),
                        entry.optInt("durationSeconds", -1), entry.optInt("stopCount", -1), stopNames, entry.optInt("maneuverType", -1), intermediate, List.copyOf(vehicles)));
            }
            List<String> labels = new ArrayList<>();
            JSONArray tags = item.optJSONArray("labels");
            if (tags != null) for (int k = 0; k < tags.length(); k++) labels.add(tags.getString(k));
            routes.add(new Route(item.getString("type"), item.getInt("distanceMeters"),
                    item.getInt("durationSeconds"), item.getInt("transfers"), steps, labels));
        }
        return routes;
    }
}
