package dev.core.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A small logger with a per-module prefix.
 *
 * <p>Core Lib keeps one logger per module so that a crash report or a log file
 * makes it obvious which module wrote a line.
 */
public interface CoreLogger {
	/** @return the module prefix */
	String prefix();

	/** Logs at info level. Uses SLF4J {@code {}} placeholders. */
	default void info(String message, Object... args) {
		LoggerFactory.getLogger("CoreLib/" + prefix()).info(message, args);
	}

	/** Logs at warn level. */
	default void warn(String message, Object... args) {
		LoggerFactory.getLogger("CoreLib/" + prefix()).warn(message, args);
	}

	/** Logs at error level. */
	default void error(String message, Object... args) {
		LoggerFactory.getLogger("CoreLib/" + prefix()).error(message, args);
	}

	/** Logs a throwable at error level. */
	default void error(String message, Throwable throwable) {
		LoggerFactory.getLogger("CoreLib/" + prefix()).error(message, throwable);
	}

	/** Logs at debug level. */
	default void debug(String message, Object... args) {
		LoggerFactory.getLogger("CoreLib/" + prefix()).debug(message, args);
	}

	/**
	 * Creates a logger.
	 *
	 * @param prefix the module id
	 * @return a prefixed logger
	 */
	static CoreLogger forModule(String prefix) {
		String safePrefix = prefix == null || prefix.isBlank() ? "unknown" : prefix;
		Logger logger = LoggerFactory.getLogger("CoreLib/" + safePrefix);

		return new CoreLogger() {
			@Override
			public String prefix() {
				return safePrefix;
			}

			@Override
			public void info(String message, Object... args) {
				logger.info(message, args);
			}

			@Override
			public void warn(String message, Object... args) {
				logger.warn(message, args);
			}

			@Override
			public void error(String message, Object... args) {
				logger.error(message, args);
			}

			@Override
			public void error(String message, Throwable throwable) {
				logger.error(message, throwable);
			}

			@Override
			public void debug(String message, Object... args) {
				logger.debug(message, args);
			}
		};
	}
}
