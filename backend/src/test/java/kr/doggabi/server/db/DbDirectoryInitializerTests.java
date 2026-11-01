package kr.doggabi.server.db;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DbDirectoryInitializerTests {

	@TempDir
	Path tempDir;

	@Test
	void createsMissingParentDirectories() {
		Path dbFile = tempDir.resolve("a/b/app.db");
		MockEnvironment env = new MockEnvironment().withProperty("doggabi.db.path", dbFile.toString());

		assertThat(DbDirectoryInitializer.prepare(env)).isEqualTo(dbFile);
		assertThat(dbFile.getParent()).isDirectory();
	}

	@Test
	void rejectsBlankPath() {
		MockEnvironment env = new MockEnvironment().withProperty("doggabi.db.path", "");

		assertThatThrownBy(() -> DbDirectoryInitializer.prepare(env))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("blank");
	}

	@Test
	void rejectsRelativePathOutsideLocalProfile() {
		MockEnvironment env = new MockEnvironment().withProperty("doggabi.db.path", "./data/app.db");

		assertThatThrownBy(() -> DbDirectoryInitializer.prepare(env))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("absolute");
	}

	@Test
	void allowsRelativePathInLocalProfile() {
		Path relative = Path.of("build", "test-db", "relative", "app.db");
		MockEnvironment env = new MockEnvironment().withProperty("doggabi.db.path", relative.toString());
		env.setActiveProfiles("local");

		assertThat(DbDirectoryInitializer.prepare(env)).isEqualTo(relative.toAbsolutePath().normalize());
	}
}
