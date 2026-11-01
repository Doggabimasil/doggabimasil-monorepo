package kr.doggabi.server;

import kr.doggabi.server.db.DbDirectoryInitializer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ServerApplication {

	public static void main(String[] args) {
		SpringApplication app = new SpringApplication(ServerApplication.class);
		app.addListeners(new DbDirectoryInitializer());
		app.run(args);
	}
}
