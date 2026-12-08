package com.gallop.fastddd.maven.plugin;

import org.apache.maven.plugin.logging.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * 收集 WARN / ERROR 行的测试日志：Mojo 在无 Maven 容器下运行需要 {@code setLog}，
 * 失败消息不得经日志泄漏密码，故断言时可直接检查 {@link #warnings} / {@link #errors}。
 *
 * @author gallop
 * @since 1.0.8
 */
final class RecordingLog implements Log {

    final List<String> warnings = new ArrayList<>();
    final List<String> errors = new ArrayList<>();

    @Override public boolean isDebugEnabled() { return false; }
    @Override public boolean isInfoEnabled() { return true; }
    @Override public boolean isWarnEnabled() { return true; }
    @Override public boolean isErrorEnabled() { return true; }

    @Override public void debug(CharSequence content) { }
    @Override public void debug(CharSequence content, Throwable throwable) { }
    @Override public void debug(Throwable throwable) { }

    @Override public void info(CharSequence content) { }
    @Override public void info(CharSequence content, Throwable throwable) { }
    @Override public void info(Throwable throwable) { }

    @Override public void warn(CharSequence content) { warnings.add(String.valueOf(content)); }
    @Override public void warn(CharSequence content, Throwable throwable) { warnings.add(String.valueOf(content)); }
    @Override public void warn(Throwable throwable) { warnings.add(String.valueOf(throwable)); }

    @Override public void error(CharSequence content) { errors.add(String.valueOf(content)); }
    @Override public void error(CharSequence content, Throwable throwable) { errors.add(String.valueOf(content)); }
    @Override public void error(Throwable throwable) { errors.add(String.valueOf(throwable)); }
}
