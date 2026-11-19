package kr.doggabi.masil.map;

import java.time.LocalTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Reviewed local visitor information; separate from the still limited public site API. */
public final class SiteVisitingInfo {
    public static final class Season {
        public final String label, open, close, lastEntry;
        private final List<Integer> months = new ArrayList<>();
        Season(JSONObject json) throws JSONException {
            label = json.getString("label"); open = json.getString("open"); close = json.getString("close");
            lastEntry = json.isNull("lastEntry") ? null : json.getString("lastEntry");
            LocalTime.parse(open); LocalTime.parse(close);
            if (lastEntry != null) LocalTime.parse(lastEntry);
            JSONArray array = json.getJSONArray("months");
            for (int i = 0; i < array.length(); i++) months.add(array.getInt(i));
        }
    }
    public final String siteId, name, checkedAt, regularClosure, holidayException;
    public final String hoursSourceTitle, hoursSourceUrl, feeSourceTitle, feeSourceUrl;
    public final List<Season> seasons;
    private final JSONObject fees;
    private SiteVisitingInfo(JSONObject json) throws JSONException {
        siteId = json.getString("siteId"); name = json.getString("name"); checkedAt = json.getString("checkedAt");
        LocalDate.parse(checkedAt);
        regularClosure = json.getString("regularClosure"); holidayException = json.getString("holidayException");
        fees = json.getJSONObject("fees");
        JSONObject hours = json.getJSONObject("sources").getJSONObject("hours");
        JSONObject fee = json.getJSONObject("sources").getJSONObject("fees");
        hoursSourceTitle = hours.getString("title"); hoursSourceUrl = hours.getString("url");
        feeSourceTitle = fee.getString("title"); feeSourceUrl = fee.getString("url");
        if (!hoursSourceUrl.startsWith("https://") || !feeSourceUrl.startsWith("https://"))
            throw new IllegalArgumentException("Official HTTPS sources required");
        List<Season> list = new ArrayList<>();
        boolean[] covered = new boolean[13];
        JSONArray array = json.getJSONArray("seasons");
        for (int i = 0; i < array.length(); i++) {
            Season season = new Season(array.getJSONObject(i));
            for (int month : season.months) {
                if (month < 1 || month > 12 || covered[month]) throw new IllegalArgumentException("Overlapping months");
                covered[month] = true;
            }
            list.add(season);
        }
        for (int month = 1; month <= 12; month++) if (!covered[month]) throw new IllegalArgumentException("Missing month");
        seasons = Collections.unmodifiableList(list);
    }
    public Season season(int month) {
        for (Season season : seasons) if (season.months.contains(month)) return season;
        throw new IllegalArgumentException("Invalid month");
    }
    public String hoursSummary(int month) {
        Season s = season(month);
        return s.open + "–" + s.close;
    }
    public String compactHoursSummary(int month) {
        Season s = season(month);
        return hoursSummary(month) + (s.lastEntry == null ? "" : " · 입장 마감 " + s.lastEntry)
                + " · " + ("월요일 휴무".equals(regularClosure) ? "월 휴무" : regularClosure);
    }
    public String lastEntrySummary(int month) {
        String lastEntry = season(month).lastEntry;
        return lastEntry == null ? null : lastEntry + " 입장 마감";
    }

    public String hoursDetails() {
        StringBuilder text = new StringBuilder();
        for (Season s : seasons) text.append(s.label).append("\n").append(s.open).append("–").append(s.close)
                .append(s.lastEntry == null ? " · 별도 입장 마감 안내 없음" : " · " + s.lastEntry + " 입장 마감").append("\n\n");
        text.append(regularClosure);
        if (!holidayException.isEmpty()) text.append("\n").append(holidayException);
        return text.toString();
    }
    public String feeSummary() {
        return fees.optInt("individualWon") == 0 ? "무료" : "일반 " + money(fees.optInt("individualWon")) ;
    }
    private static String money(int won) { return String.format(java.util.Locale.KOREA, "%,d원", won); }
    public static final class FeeRow {
        public final String label, value, detail;
        FeeRow(String label, String value, String detail) {
            this.label = label; this.value = value; this.detail = detail;
        }
    }
    public List<FeeRow> feeRows() throws JSONException {
        if (fees.getInt("individualWon") == 0)
            return Collections.singletonList(new FeeRow("개인·단체", "무료", "연령과 인원에 관계없이 무료로 관람할 수 있어요."));
        JSONArray domestic = fees.getJSONArray("domesticPaidAges"), foreign = fees.getJSONArray("foreignPaidAges");
        List<FeeRow> rows = new ArrayList<>();
        rows.add(new FeeRow("일반 개인", money(fees.getInt("individualWon")),
                "내국인 만 " + domestic.getInt(0) + "~" + domestic.getInt(1) + "세\n외국인 만 " + foreign.getInt(0) + "~" + foreign.getInt(1) + "세"));
        rows.add(new FeeRow("단체", money(fees.getInt("groupWon")) + " / 1인", fees.getInt("groupMinimum") + "인 이상"));
        rows.add(new FeeRow("지역주민", fees.getInt("residentDiscountPercent") + "% 할인", fees.getString("residentDistrict") + " 주민 · 증빙 필요"));
        return Collections.unmodifiableList(rows);
    }
    public List<FeeRow> freeAdmissionRows() throws JSONException {
        if (fees.getInt("individualWon") == 0) return Collections.emptyList();
        List<FeeRow> rows = new ArrayList<>();
        rows.add(new FeeRow("내국인", fees.getString("freeDomesticAges"), ""));
        rows.add(new FeeRow("외국인", fees.getString("freeForeignAges"), ""));
        rows.add(new FeeRow("그 밖의 대상", fees.getString("otherFree"), "전체 대상은 공식 안내에서 확인"));
        rows.add(new FeeRow("문화가 있는 날", fees.getString("freeDay"), ""));
        return Collections.unmodifiableList(rows);
    }
    public String feeProof() { return fees.optString("proof", ""); }
    public String feeDetails() throws JSONException {
        if (fees.getInt("individualWon") == 0) return "누구나 무료로 관람할 수 있어요.\n개인·단체 구분 없이 무료입니다.";
        JSONArray domestic = fees.getJSONArray("domesticPaidAges"), foreign = fees.getJSONArray("foreignPaidAges");
        return "일반 개인 · " + money(fees.getInt("individualWon"))
                + "\n내국인 만 " + domestic.getInt(0) + "~" + domestic.getInt(1) + "세 / 외국인 만 " + foreign.getInt(0) + "~" + foreign.getInt(1) + "세"
                + "\n\n단체 · " + fees.getInt("groupMinimum") + "인 이상, 1인 " + money(fees.getInt("groupWon"))
                + "\n\n지역주민 · " + fees.getString("residentDistrict") + " 주민 " + fees.getInt("residentDiscountPercent") + "% 할인"
                + "\n\n나이 기준 무료\n내국인 " + fees.getString("freeDomesticAges") + "\n외국인 " + fees.getString("freeForeignAges")
                + "\n\n그 밖의 무료 대상\n" + fees.getString("otherFree") + "\n" + fees.getString("freeDay")
                + "\n\n" + fees.getString("proof") + "\n전체 무료·할인 대상과 적용 조건은 공식 안내를 확인해 주세요.";
    }
    public static SiteVisitingInfo parseItem(JSONObject item) throws JSONException {
        SiteVisitingInfo info = new SiteVisitingInfo(item);
        info.feeDetails();
        return info;
    }
    public static Map<String, SiteVisitingInfo> parse(String text) throws JSONException {
        JSONObject root = new JSONObject(text);
        if (root.getInt("schemaVersion") != 1) throw new IllegalArgumentException("Unknown visiting info schema");
        Map<String, SiteVisitingInfo> result = new LinkedHashMap<>();
        JSONArray items = root.getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            SiteVisitingInfo info = new SiteVisitingInfo(items.getJSONObject(i));
            info.feeDetails();
            if (result.put(info.siteId, info) != null) throw new IllegalArgumentException("Duplicate site");
        }
        return Collections.unmodifiableMap(result);
    }
}
