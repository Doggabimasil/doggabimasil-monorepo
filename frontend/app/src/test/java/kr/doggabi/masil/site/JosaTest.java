package kr.doggabi.masil.site;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class JosaTest {
    @Test public void picksParticleByFinalConsonant() {
        assertEquals("가", Josa.pick("신덕왕후", "이", "가"));
        assertEquals("이", Josa.pick("한용운", "이", "가"));
        assertEquals("과", Josa.pick("한용운", "과", "와"));
        assertEquals("과", Josa.pick("경종", "과", "와"));
        assertEquals("와", Josa.pick("신덕왕후", "과", "와"));
    }
}
