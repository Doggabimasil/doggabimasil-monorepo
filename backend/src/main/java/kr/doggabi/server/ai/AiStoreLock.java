package kr.doggabi.server.ai;

import jakarta.annotation.PreDestroy;
import java.nio.channels.*;
import java.nio.file.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Prevent a second JVM from recovering requests owned by a live API process. Single-VM design. */
@Component
final class AiStoreLock {
    private final FileChannel channel;
    private final FileLock lock;
    AiStoreLock(Environment env) throws java.io.IOException {
        Path db=Path.of(env.getRequiredProperty("doggabi.db.path")).toAbsolutePath().normalize();
        channel=FileChannel.open(db.resolveSibling(db.getFileName()+".ai.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
        try {
            lock=channel.tryLock();
            if(lock==null) throw new IllegalStateException("AI request store is already in use");
        } catch(RuntimeException e) { channel.close(); throw new IllegalStateException("AI request store is already in use"); }
    }
    @PreDestroy void close() throws java.io.IOException { lock.release(); channel.close(); }
}
