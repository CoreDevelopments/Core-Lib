package dev.core.impl.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.loader.api.FabricLoader;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * File helpers for config, social, profile and keybind data.
 *
 * <p>All writes go through a single daemon thread and use a temporary file plus
 * an atomic move, so a crash cannot leave a half written JSON file.
 */
public final class Io {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib/IO");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final ScheduledExecutorService IO = Executors.newSingleThreadScheduledExecutor(task -> {
		Thread thread = new Thread(task, "CoreLib-IO");
		thread.setDaemon(true);
		return thread;
	});

	private Io() {
	}

	/** @return the Core Lib data directory, {@code config/corelib} */
	public static Path baseDir() {
		return FabricLoader.getInstance().getConfigDir().resolve("corelib");
	}

	/** @return the directory for global profile files */
	public static Path profileDir() {
		return baseDir().resolve("profiles");
	}

	/** @return the directory for exported files */
	public static Path exportDir() {
		return baseDir().resolve("exports");
	}

	/** Creates a directory when it does not exist. */
	public static void ensureDir(Path directory) {
		try {
			Files.createDirectories(directory);
		} catch (IOException exception) {
			LOGGER.error("Could not create directory {}", directory, exception);
		}
	}

	/** @return the Gson instance with pretty printing */
	public static Gson gson() {
		return GSON;
	}

	/**
	 * Reads a JSON object.
	 *
	 * @param file the file
	 * @return the object, or {@code null} when missing or invalid
	 */
	public static @Nullable JsonObject readObject(Path file) {
		if (!Files.isRegularFile(file)) {
			return null;
		}

		try {
			String text = Files.readString(file, StandardCharsets.UTF_8);
			JsonElement element = JsonParser.parseString(text);

			if (element.isJsonObject()) {
				return element.getAsJsonObject();
			}

			LOGGER.warn("Ignoring {}: the root is not a JSON object", file);
		} catch (Exception exception) {
			LOGGER.warn("Could not read {}: {}", file, exception.getMessage());
		}

		return null;
	}

	/**
	 * Writes a JSON object on the IO thread.
	 *
	 * @param file the target file
	 * @param json the object
	 */
	public static void writeAsync(Path file, JsonObject json) {
		String text = GSON.toJson(json);
		IO.execute(() -> writeNow(file, text));
	}

	/**
	 * Writes a JSON object after a delay. A previous task with the same key is not
	 * cancelled here; callers debounce on their side.
	 *
	 * @param file   the target
	 * @param json   the object
	 * @param millis the delay
	 */
	public static void writeLater(Path file, JsonObject json, long millis) {
		String text = GSON.toJson(json);
		IO.schedule(() -> writeNow(file, text), Math.max(1, millis), TimeUnit.MILLISECONDS);
	}

	/**
	 * Writes text synchronously. Use this on the IO thread, during shutdown, or for
	 * small files that must be readable right after the write (profiles).
	 */
	public static void writeNow(Path file, String text) {
		ensureDir(file.getParent());

		try {
			Path temp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(temp, text, StandardCharsets.UTF_8);

			try {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicFailure) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException exception) {
			LOGGER.error("Could not write {}", file, exception);
		}
	}

	/** @return the last modified time in millis, or 0 */
	public static long modifiedAt(Path file) {
		try {
			return Files.isRegularFile(file) ? Files.getLastModifiedTime(file).toMillis() : 0L;
		} catch (IOException exception) {
			return 0L;
		}
	}

	/** @return the file name without its extension, made safe for a file name */
	public static String safeFileName(String name) {
		String safe = name.trim().replaceAll("[^A-Za-z0-9 _.-]", "_");

		if (safe.isBlank()) {
			safe = "profile";
		}

		return safe;
	}

	/** @return the IO executor, for callers that must run off the main thread */
	public static ScheduledExecutorService executor() {
		return IO;
	}
}
