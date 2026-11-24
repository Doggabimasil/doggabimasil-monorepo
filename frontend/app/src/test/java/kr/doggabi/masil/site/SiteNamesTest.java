package kr.doggabi.masil.site;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

/** 영어·중국어 화면에 보여 주는 장소·인물 이름. */
public class SiteNamesTest {

    private static Map<String, String> names(String folder) throws Exception {
        Map<String, String> out = new HashMap<>();
        NodeList nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/res/" + folder + "/site_names.xml")).getElementsByTagName("string");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element e = (Element) nodes.item(i);
            out.put(e.getAttribute("name"), e.getTextContent());
        }
        return out;
    }

    @Test
    public void everyServedSiteHasItsOwnNames() {
        for (String id : new String[]{"JEONGNEUNG", "UIREUNG", "SIMWOOJANG"}) {
            assertTrue(id, SiteNames.siteRes(id) != 0);
            assertTrue(id, SiteNames.personaRes(id) != 0);
        }
        // 앱이 모르는 장소는 서버가 준 이름을 그대로 쓴다.
        assertEquals(0, SiteNames.siteRes("GYEONGBOKGUNG"));
        assertEquals(0, SiteNames.personaRes(null));
    }

    /** 화면의 이름은 인물 답변의 표기(ai 용어집)와 같아야 한다. */
    @Test
    public void translatedNamesFollowTheAnswerSpelling() throws Exception {
        Map<String, String> en = names("values-en");
        assertEquals("Jeongneung", en.get("site_name_jeongneung"));
        assertEquals("Uireung", en.get("site_name_uireung"));
        assertEquals("Simujang", en.get("site_name_simwoojang"));
        assertEquals("Queen Sindeok", en.get("persona_name_jeongneung"));
        assertEquals("King Gyeongjong", en.get("persona_name_uireung"));
        assertEquals("Han Yong-un", en.get("persona_name_simwoojang"));
        Map<String, String> zh = names("values-zh-rCN");
        assertEquals("贞陵", zh.get("site_name_jeongneung"));
        assertEquals("懿陵", zh.get("site_name_uireung"));
        assertEquals("寻牛庄", zh.get("site_name_simwoojang"));
        assertEquals("神德王后", zh.get("persona_name_jeongneung"));
        assertEquals("景宗", zh.get("persona_name_uireung"));
        assertEquals("韩龙云", zh.get("persona_name_simwoojang"));
    }

    /** 한국어 화면의 기본 이름은 서버가 주는 이름과 같다(서버 이름이 없을 때만 쓰인다). */
    @Test
    public void koreanNamesEqualTheServerNames() throws Exception {
        Map<String, String> ko = names("values");
        assertEquals("정릉", ko.get("site_name_jeongneung"));
        assertEquals("경종", ko.get("persona_name_uireung"));
        assertEquals("한용운", ko.get("persona_name_simwoojang"));
    }
}
