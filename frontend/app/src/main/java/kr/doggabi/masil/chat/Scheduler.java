package kr.doggabi.masil.chat;

/** 시간 제한 처리를 테스트에서 바꿀 수 있게 분리한다. */
public interface Scheduler {

    interface Task {
        void cancel();
    }

    Task schedule(Runnable runnable, long delayMs);
}
