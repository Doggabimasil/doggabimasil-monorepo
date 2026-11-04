package kr.doggabi.server.db;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

// SQLite는 DB 파일은 만들지만 상위 폴더는 만들지 않으므로 DataSource 생성 전에 폴더를 준비한다.
// 빈 경로는 SQLite가 재시작 시 사라지는 임시 DB를 열고, 상대 경로는 실행 위치에 따라 달라지므로
// 배포(local 외 프로필)에서는 절대 경로만 허용한다.
public class DbDirectoryInitializer implements ApplicationListener<ApplicationEnvironmentPreparedEvent> {

	private static final Logger log = LoggerFactory.getLogger(DbDirectoryInitializer.class);

	@Override
	public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
		prepare(event.getEnvironment());
	}

	static Path prepare(Environment env) {
		String raw = env.getRequiredProperty("doggabi.db.path");
		if (raw.isBlank()) {
			throw new IllegalStateException("doggabi.db.path (DB_PATH) is blank");
		}
		Path configured = Path.of(raw);
		if (!configured.isAbsolute() && !env.matchesProfiles("local")) {
			throw new IllegalStateException("DB_PATH must be an absolute path outside the local profile: " + raw);
		}

		Path dbFile = configured.toAbsolutePath().normalize();
		try {
			Files.createDirectories(dbFile.getParent());
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot create DB directory: " + dbFile.getParent(), e);
		}
		log.info("SQLite DB file: {}", dbFile);
		return dbFile;
	}
}
