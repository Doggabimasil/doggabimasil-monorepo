package kr.doggabi.masil.map;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AppLanguage;
import kr.doggabi.masil.site.LocalizedContent;

/**
 * 관람 안내(시간·요금)를 화면 언어로 만든다.
 * 한국어 화면은 SiteVisitingInfo가 만드는 지금 문구를 그대로 쓰고, 다른 언어는 문구 틀(문자열 자원)과
 * 자료에 한국어로 적힌 문구의 번역(LocalizedContent.phrase)으로 같은 내용을 만든다.
 */
final class VisitingInfoText {

    private VisitingInfoText() {
    }

    private static boolean korean(Context context) {
        return AppLanguage.current(context) == AppLanguage.KOREAN;
    }

    /** 자료에 한국어로 적힌 문구(기간·휴무·대상). */
    static String data(Context context, String korean) {
        return LocalizedContent.phrase(context, korean);
    }

    static String money(Context context, int won) {
        return context.getString(R.string.visiting_money, String.format(Locale.US, "%,d", won));
    }

    static String compactHours(Context context, SiteVisitingInfo info, int month) {
        if (korean(context)) return info.compactHoursSummary(month);
        String lastEntry = info.season(month).lastEntry;
        return info.hoursSummary(month)
                + (lastEntry == null ? "" : " · " + context.getString(R.string.visiting_last_entry_inline, lastEntry))
                + " · " + ("월요일 휴무".equals(info.regularClosure)
                ? context.getString(R.string.visiting_closed_monday_short) : data(context, info.regularClosure));
    }

    static String feeSummary(Context context, SiteVisitingInfo info) {
        if (korean(context)) return info.feeSummary();
        int won = info.fees.optInt("individualWon");
        return won == 0 ? context.getString(R.string.visiting_free)
                : context.getString(R.string.visiting_fee_general, money(context, won));
    }

    static List<SiteVisitingInfo.FeeRow> feeRows(Context context, SiteVisitingInfo info) throws JSONException {
        if (korean(context)) return info.feeRows();
        if (info.fees.getInt("individualWon") == 0) {
            return Collections.singletonList(new SiteVisitingInfo.FeeRow(context.getString(R.string.visiting_row_everyone),
                    context.getString(R.string.visiting_free), context.getString(R.string.visiting_row_everyone_detail)));
        }
        JSONArray domestic = info.fees.getJSONArray("domesticPaidAges"), foreign = info.fees.getJSONArray("foreignPaidAges");
        List<SiteVisitingInfo.FeeRow> rows = new ArrayList<>();
        rows.add(new SiteVisitingInfo.FeeRow(context.getString(R.string.visiting_row_individual),
                money(context, info.fees.getInt("individualWon")),
                context.getString(R.string.visiting_row_individual_ages, domestic.getInt(0), domestic.getInt(1),
                        foreign.getInt(0), foreign.getInt(1))));
        rows.add(new SiteVisitingInfo.FeeRow(context.getString(R.string.visiting_row_group),
                context.getString(R.string.visiting_row_group_price, money(context, info.fees.getInt("groupWon"))),
                context.getString(R.string.visiting_row_group_minimum, info.fees.getInt("groupMinimum"))));
        rows.add(new SiteVisitingInfo.FeeRow(context.getString(R.string.visiting_row_resident),
                context.getString(R.string.visiting_row_resident_discount, info.fees.getInt("residentDiscountPercent")),
                context.getString(R.string.visiting_row_resident_detail, data(context, info.fees.getString("residentDistrict")))));
        return Collections.unmodifiableList(rows);
    }

    static List<SiteVisitingInfo.FeeRow> freeRows(Context context, SiteVisitingInfo info) throws JSONException {
        if (korean(context)) return info.freeAdmissionRows();
        if (info.fees.getInt("individualWon") == 0) return Collections.emptyList();
        List<SiteVisitingInfo.FeeRow> rows = new ArrayList<>();
        rows.add(new SiteVisitingInfo.FeeRow(context.getString(R.string.visiting_row_domestic),
                data(context, info.fees.getString("freeDomesticAges")), ""));
        rows.add(new SiteVisitingInfo.FeeRow(context.getString(R.string.visiting_row_foreign),
                data(context, info.fees.getString("freeForeignAges")), ""));
        rows.add(new SiteVisitingInfo.FeeRow(context.getString(R.string.visiting_row_others),
                data(context, info.fees.getString("otherFree")), context.getString(R.string.visiting_row_others_detail)));
        rows.add(new SiteVisitingInfo.FeeRow(context.getString(R.string.visiting_row_culture_day),
                data(context, info.fees.getString("freeDay")), ""));
        return Collections.unmodifiableList(rows);
    }

    /** 표의 "11월 기준"에 쓰는 달 이름: 11월 · November · 11月. */
    static String month(Context context, int month) {
        return java.time.Month.of(month).getDisplayName(java.time.format.TextStyle.FULL,
                AppLanguage.current(context).speechLocale());
    }
}
