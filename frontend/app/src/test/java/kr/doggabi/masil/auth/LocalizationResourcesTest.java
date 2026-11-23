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

    /** 답변·음성 요청의 언어 값: 한국어는 보내지 않고(null), 영어·중국어만 태그를 보낸다. */
    @Test
    public void answerLanguageIsOmittedForKorean() {
        assertEquals(null, AppLanguage.KOREAN.answerLanguage());
        assertEquals("en", AppLanguage.ENGLISH.answerLanguage());
        assertEquals("zh-CN", AppLanguage.CHINESE.answerLanguage());
        assertEquals(AppLanguage.CHINESE, AppLanguage.ofAnswer("zh-CN"));
        assertEquals(AppLanguage.KOREAN, AppLanguage.ofAnswer(null));
        assertEquals(AppLanguage.KOREAN, AppLanguage.ofAnswer("ja"));
        assertEquals("en-US", AppLanguage.ENGLISH.speechTag());
        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguage.CHINESE.speechLocale());
        // 번체 중국어 기기도 중국어로 보고 간체 화면을 보여 준다.
        assertEquals(AppLanguage.CHINESE, AppLanguage.of(Locale.TRADITIONAL_CHINESE));
    }
}
