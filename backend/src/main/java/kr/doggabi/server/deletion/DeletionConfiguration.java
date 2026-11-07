package kr.doggabi.server.deletion;
import java.time.Clock;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
@Configuration @EnableScheduling
public class DeletionConfiguration { @Bean Clock deletionClock() { return Clock.systemUTC(); } }
