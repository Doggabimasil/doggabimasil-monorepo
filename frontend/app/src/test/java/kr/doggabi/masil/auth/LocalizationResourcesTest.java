package kr.doggabi.masil.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * 화면 문구 번역(영어 values-en, 중국어 간체 values-zh-rCN)이 한국어 기본 문구와 맞는지 확인한다.
 * - 번역할 문구(translatable=false 제외)가 두 언어에 모두 있어야 한다.
 * - 번역에 원문에 없는 서식 인자(%1$s 등)가 있으면 안 된다(한국어 조사용 인자는 번역에서 빠질 수 있음).
 */
public class LocalizationResourcesTest {

    private static final File RES = new File("src/main/res");
    private static final Pattern FORMAT = Pattern.compile("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[sdfxXc]");

    private static Map<String, String> strings(String folder) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        File[] files = new File(RES, folder).listFiles((dir, name) -> name.endsWith(".xml"));
        if (files == null) return out;
        for (File file : files) {
            NodeList nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                    .getElementsByTagName("string");
            for (int i = 0; i < nodes.getLength(); i++) {
                Element e = (Element) nodes.item(i);
                if ("false".equals(e.getAttribute("translatable"))) continue;
                out.put(e.getAttribute("name"), e.getTextContent());
            }
        }
        return out;
    }

    private static TreeSet<String> formats(String text) {
        TreeSet<String> out = new TreeSet<>();
        Matcher m = FORMAT.matcher(text);
        while (m.find()) out.add(m.group());
        return out;
    }

    private static void check(String folder) throws Exception {
        Map<String, String> ko = strings("values");
        Map<String, String> tr = strings(folder);
        List<String> missing = new ArrayList<>();
        for (String name : ko.keySet()) if (!tr.containsKey(name)) missing.add(name);
        assertEquals(folder + " 번역이 빠진 문구: " + missing, 0, missing.size());
        for (Map.Entry<String, String> e : tr.entrySet()) {
            String source = ko.get(e.getKey());
            assertTrue(folder + "에만 있는 문구: " + e.getKey(), source != null);
            assertTrue(folder + " 서식 인자 불일치: " + e.getKey(),
                    formats(source).containsAll(formats(e.getValue())));
        }
    }

    @Test
    public void englishCoversEveryScreenString() throws Exception {
        check("values-en");
    }

    @Test
    public void simplifiedChineseCoversEveryScreenString() throws Exception {
        check("values-zh-rCN");
    }

    /** 정릉·의릉·심우장은 "번역 (한국어)"로 한국어를 괄호로 함께 보여 주고, 지도 시설 이름은 번역만 쓴다. */
    @Test
    public void translatedPlaceNamesKeepKoreanOnlyForMainSites() throws Exception {
        java.util.Set<String> mainSites = new java.util.HashSet<>(java.util.Arrays.asList(
                "place_jeongneung", "place_uireung", "place_simwoojang"));
        Map<String, String> ko = strings("values");
        for (String folder : new String[]{"values-en", "values-zh-rCN"}) {
            Map<String, String> tr = strings(folder);
            for (Map.Entry<String, String> e : ko.entrySet()) {
                if (!e.getKey().startsWith("place_")) continue;
                String value = tr.get(e.getKey());
                if (mainSites.contains(e.getKey())) {
                    assertTrue(folder + " " + e.getKey() + ": " + value, value.endsWith(" (" + e.getValue() + ")"));
                } else {
                    assertTrue(folder + " 시설 이름에 한국어가 없어야 함: " + value, !value.matches(".*[가-힣].*"));
                }
            }
        }
    }

    @Test
    public void languageChoicesMatchLocaleConfig() throws Exception {
        String config = new String(java.nio.file.Files.readAllBytes(new File(RES, "xml/locales_config.xml").toPath()), "UTF-8");
        for (AppLanguage language : AppLanguage.values()) {
            assertTrue("locales_config에 " + language.tag + " 없음", config.contains("\"" + language.tag + "\""));
        }
        assertEquals(AppLanguage.ENGLISH, AppLanguage.of(Locale.US));
        assertEquals(AppLanguage.CHINESE, AppLanguage.of(Locale.SIMPLIFIED_CHINESE));
        assertEquals(AppLanguage.KOREAN, AppLanguage.of(Locale.JAPAN));
    }
}
