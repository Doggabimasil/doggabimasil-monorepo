package kr.doggabi.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@SpringBootApplication
public class ServerApplication {

	public static void main(String[] args) throws IOException {
		ensureDbDirectory();
		SpringApplication.run(ServerApplication.class, args);
	}

	// SQLite는 DB 파일은 만들지만 상위 폴더는 만들지 않으므로 실행 전에 폴더를 준비한다.
	private static void ensureDbDirectory() throws IOException {
		String dbPath = System.getenv().getOrDefault("DB_PATH", "./data/doggabimasil.db");
		Path parent = Path.of(dbPath).toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
	}
}
