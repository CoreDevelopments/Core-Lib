package dev.core.impl.changelog;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.loader.api.FabricLoader;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.core.impl.util.Io;

/**
 * Loads changelog updates from the Modrinth project pages linked in
 * {@code config/corelib/changelog.json}. With no links configured no network
 * requests are made and the Changelog page stays empty.
 */
public final class ChangelogManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib/Changelog");
	private static final Path FILE = Io.baseDir().resolve("changelog.json");
	private static final String API = "https://api.modrinth.com/v2";
	private static final int MAX_LINKS = 20;
	private static final int MAX_VERSIONS = 12;
	private static final int MAX_CHANGELOG_LINES = 12;
	private static final int MAX_LINE_CHARS = 280;
	private static final long REFRESH_MS = 5L * 60L * 1000L;
	private static final Pattern SLUG = Pattern.compile("[A-Za-z0-9_-]{1,64}");
	private static final Pattern BR = Pattern.compile("(?i)<br\\s*/?>");
	private static final Pattern HTML = Pattern.compile("<[^>]+>");
	private static final Pattern IMAGE = Pattern.compile("!\\[[^\\]]*\\]\\([^)]*\\)");
	private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\([^)]*\\)");
	private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneId.systemDefault());
	private static final Object LOCK = new Object();
	private static final ExecutorService FETCHER = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "CoreLib-Changelog");
		thread.setDaemon(true);
		return thread;
	});
	private static final HttpClient HTTP = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(8))
		.followRedirects(HttpClient.Redirect.NORMAL)
		.build();

	private static volatile Snapshot snapshot = new Snapshot(List.of(), List.of(), List.of(), false, 0L);
	private static volatile boolean fetching;
	private static boolean loaded;
	private static int pollTimer;
	private static long lastCheckedAt;
	private static long lastModified = -1L;
	private static volatile String installedVersion = "";
	private static volatile boolean versionLoaded;

	private ChangelogManager() {
	}

	/** One line of rendered changelog text. */
	public record Line(boolean bullet, String text) {
	}

	/** One Modrinth version entry. */
	public record Entry(String projectTitle, String projectSlug, String versionNumber, String name, String type, String date, long publishedAt, String minecraft, String loaders, List<Line> lines) {
		/** @return the version name, with the version number added when it is not already part of the name */
		public String versionLabel() {
			String display = name == null ? "" : name.trim();
			String number = versionNumber == null ? "" : versionNumber.trim();

			if (display.isEmpty()) {
				return number;
			}

			if (number.isEmpty() || display.toLowerCase(Locale.ROOT).contains(number.toLowerCase(Locale.ROOT))) {
				return display;
			}

			return display + "  ·  " + number;
		}

		/** @return Release, Beta or Alpha */
		public String typeLabel() {
			return switch (type == null ? "" : type.toLowerCase(Locale.ROOT)) {
				case "beta" -> "Beta";
				case "alpha" -> "Alpha";
				default -> "Release";
			};
		}

		/** @return the Minecraft version and loader line, or Modrinth when both are missing */
		public String metaLine() {
			String mc = minecraft == null ? "" : minecraft.trim();
			String ld = loaders == null ? "" : loaders.trim();

			if (mc.isEmpty() && ld.isEmpty()) {
				return "Modrinth";
			}

			if (mc.isEmpty()) {
				return ld;
			}

			if (ld.isEmpty()) {
				return "Minecraft " + mc;
			}

			return "Minecraft " + mc + "  ·  " + ld;
		}
	}

	/** One linked Modrinth project and its versions. */
	public record Project(String slug, String title, @Nullable String error, List<Entry> entries) {
	}

	/** Immutable view of the loaded links and fetched updates. */
	public record Snapshot(List<String> links, List<String> configErrors, List<Project> projects, boolean loading, long fetchedAt) {
	}

	/** @return the installed Core Lib version, for example {@code 1.2.0} */
	public static String installedVersion() {
		if (!versionLoaded) {
			synchronized (ChangelogManager.class) {
				if (!versionLoaded) {
					String version = "";
					var container = FabricLoader.getInstance().getModContainer("core-lib");

					if (container.isPresent()) {
						version = container.get().getMetadata().getVersion().getFriendlyString();
					}

					installedVersion = version.isEmpty() ? "1.2.0" : version;
					versionLoaded = true;
				}
			}
		}

		return installedVersion;
	}

	/** @return the installed version with the Minecraft version, for example {@code 1.2.0+1.21.11} */
	public static String installedLabel() {
		return installedVersion() + "+1.21.11";
	}

	/** @return the current snapshot; safe to call every frame */
	public static Snapshot snapshot() {
		return snapshot;
	}

	/** Loads the links file, creates an empty one when it is missing. Called once during Core Lib start. */
	public static void init() {
		synchronized (LOCK) {
			ensureConfigLocked(true);
		}
	}

	/** Checks for edits to the links file about once per second. Called from the client tick. */
	public static void tick() {
		if (++pollTimer < 20) {
			pollTimer = 0;

			synchronized (LOCK) {
				ensureConfigLocked(true);
			}
		}
	}

	/** Reloads edited links and refreshes stale updates. Called while the Changelog page draws. */
	public static void ensureFresh() {
		long now = System.currentTimeMillis();

		synchronized (LOCK) {
			if (!loaded || now - lastCheckedAt > 1000L) {
				ensureConfigLocked(true);
			}
		}

		Snapshot current = snapshot;

		if (!current.links().isEmpty() && !fetching) {
			boolean neverFetched = current.projects().isEmpty() && current.fetchedAt() == 0L;
			boolean stale = current.fetchedAt() > 0L && now - current.fetchedAt() > REFRESH_MS;

			if (neverFetched || stale) {
				startFetch();
			}
		}
	}

	private static void ensureConfigLocked(boolean createIfMissing) {
		lastCheckedAt = System.currentTimeMillis();

		if (!Files.isRegularFile(FILE) && createIfMissing) {
			Io.writeNow(FILE, Io.gson().toJson(defaultConfig()));
		}

		boolean exists = Files.isRegularFile(FILE);
		long modified = exists ? Io.modifiedAt(FILE) : 0L;

		if (loaded && modified == lastModified) {
			return;
		}

		loaded = true;
		List<String> links = new ArrayList<>();
		List<String> errors = new ArrayList<>();

		if (exists) {
			JsonObject json = Io.readObject(FILE);

			if (json == null) {
				errors.add("Could not read config/corelib/changelog.json. Check that it is valid JSON.");
			} else if (json.has("links") && json.get("links").isJsonArray()) {
				Set<String> seen = new LinkedHashSet<>();

				for (JsonElement element : json.getAsJsonArray("links")) {
					String raw = element.isJsonPrimitive() && element.getAsJsonPrimitive().isString() ? element.getAsString() : null;
					String slug = modrinthSlug(raw);

					if (slug == null) {
						String shown = raw == null || raw.isBlank() ? "(empty link)" : raw.trim();
						String message = "Not a Modrinth project link or slug: " + shown;

						if (!errors.contains(message)) {
							errors.add(message);
						}
					} else if (!seen.contains(slug.toLowerCase(Locale.ROOT))) {
						seen.add(slug.toLowerCase(Locale.ROOT));

						if (links.size() >= MAX_LINKS) {
							String message = "Only the first " + MAX_LINKS + " linked Modrinth pages are loaded.";
							if (!errors.contains(message)) {
								errors.add(message);
							}
						} else {
							links.add(slug);
						}
					}
				}
			} else if (json.has("links")) {
				errors.add("config/corelib/changelog.json: \"links\" must be an array of Modrinth project links or slugs.");
			}
		}

		lastModified = modified;
		Snapshot before = snapshot;
		List<String> newLinks = List.copyOf(links);
		List<String> newErrors = List.copyOf(errors);
		boolean linksChanged = !before.links().equals(newLinks);
		boolean errorsChanged = !before.configErrors().equals(newErrors);

		if (linksChanged) {
			snapshot = new Snapshot(newLinks, newErrors, List.of(), !newLinks.isEmpty(), 0L);

			if (!newLinks.isEmpty()) {
				startFetch();
			}
		} else if (errorsChanged) {
			snapshot = new Snapshot(before.links(), newErrors, before.projects(), before.loading(), before.fetchedAt());
		}
	}

	private static void startFetch() {
		final List<String> links;

		synchronized (LOCK) {
			if (fetching) {
				return;
			}

			Snapshot current = snapshot;

			if (current.links().isEmpty()) {
				return;
			}

			fetching = true;
			links = current.links();
			snapshot = new Snapshot(links, current.configErrors(), current.projects(), true, current.fetchedAt());
		}

		FETCHER.execute(() -> {
			List<Project> projects = new ArrayList<>(links.size());

			for (String slug : links) {
				projects.add(fetchProject(slug));
			}

			boolean restart;

			synchronized (LOCK) {
				fetching = false;
				Snapshot now = snapshot;

				if (now.links().equals(links)) {
					snapshot = new Snapshot(links, now.configErrors(), List.copyOf(projects), false, System.currentTimeMillis());
					restart = false;
				} else {
					restart = !now.links().isEmpty();
				}
			}

			if (restart) {
				startFetch();
			}
		});
	}

	private static Project fetchProject(String slug) {
		String title = slug;

		try {
			JsonElement element = getJson(API + "/project/" + slug);

			if (element.isJsonObject()) {
				title = string(element.getAsJsonObject(), "title", slug);
			}
		} catch (Exception exception) {
			LOGGER.debug("Could not read the Modrinth project title for {}: {}", slug, exception.getMessage());
		}

		try {
			JsonElement element = getJson(API + "/project/" + slug + "/version?limit=" + MAX_VERSIONS);

			if (!element.isJsonArray()) {
				return new Project(slug, title, "Unexpected response from Modrinth for '" + slug + "'.", List.of());
			}

			JsonArray versions = element.getAsJsonArray();
			List<Entry> entries = new ArrayList<>();

			for (JsonElement versionElement : versions) {
				if (!versionElement.isJsonObject()) {
					continue;
				}

				JsonObject version = versionElement.getAsJsonObject();
				String number = string(version, "version_number", "");
				String name = string(version, "name", number);
				String type = string(version, "version_type", "release").toLowerCase(Locale.ROOT);
				String published = string(version, "date_published", "");
				long publishedAt = parsePublished(published);
				String date = formatDate(published, publishedAt);
				List<Line> lines = parseMarkdown(string(version, "changelog", ""));

				entries.add(new Entry(title, slug, number, name, type, date, publishedAt, join(version, "game_versions"), join(version, "loaders"), lines));
			}

			entries.sort((a, b) -> Long.compare(b.publishedAt(), a.publishedAt()));
			return new Project(slug, title, null, List.copyOf(entries));
		} catch (Exception exception) {
			LOGGER.warn("Could not load Modrinth changelog for {}: {}", slug, exception.getMessage());
			return new Project(slug, title, friendlyError(slug, exception), List.of());
		}
	}

	private static JsonElement getJson(String url) throws IOException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
			.timeout(Duration.ofSeconds(12))
			.header("User-Agent", "core-lib/" + installedVersion() + " (Fabric mod changelog)")
			.header("Accept", "application/json")
			.GET()
			.build();

		try {
			HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

			if (response.statusCode() / 100 != 2) {
				throw new IOException("HTTP " + response.statusCode());
			}

			return JsonParser.parseString(response.body());
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while loading " + url, exception);
		}
	}

	private static String friendlyError(String slug, Exception exception) {
		String message = exception.getMessage() == null ? "" : exception.getMessage();

		if (message.contains("404")) {
			return "Modrinth page not found for '" + slug + "'.";
		}

		if (message.contains("429")) {
			return "Modrinth rate limit reached while loading '" + slug + "'. Try again later.";
		}

		if (message.contains("Interrupted")) {
			return "Loading '" + slug + "' was interrupted.";
		}

		return "Could not load '" + slug + "' from Modrinth. Check your connection and try again.";
	}

	private static JsonObject defaultConfig() {
		JsonObject root = new JsonObject();
		root.addProperty("schema", 1);
		root.add("links", new JsonArray());
		return root;
	}

	/**
	 * Reads a Modrinth project page URL, a link without a scheme, or a bare
	 * project slug.
	 *
	 * @param raw the raw link text
	 * @return the project slug, or {@code null} when the text is not a Modrinth project page
	 */
	static @Nullable String modrinthSlug(@Nullable String raw) {
		if (raw == null) {
			return null;
		}

		String value = raw.trim();

		if (value.isEmpty()) {
			return null;
		}

		String lower = value.toLowerCase(Locale.ROOT);
		String path;

		if (lower.startsWith("https://") || lower.startsWith("http://")) {
			try {
				URI uri = URI.create(value);
				String host = uri.getHost();

				if (host == null) {
					return null;
				}

				String normalizedHost = host.toLowerCase(Locale.ROOT);

				if (!normalizedHost.equals("modrinth.com") && !normalizedHost.equals("www.modrinth.com")) {
					return null;
				}

				path = uri.getPath();
			} catch (IllegalArgumentException exception) {
				return null;
			}
		} else if (lower.startsWith("modrinth.com/") || lower.startsWith("www.modrinth.com/")) {
			path = value.substring(value.indexOf('/'));
		} else if (!value.contains("/") && !value.contains("?") && !value.contains("#")) {
			return SLUG.matcher(value).matches() ? value : null;
		} else {
			return null;
		}

		if (path == null) {
			return null;
		}

		int cut = path.indexOf('?');

		if (cut >= 0) {
			path = path.substring(0, cut);
		}

		cut = path.indexOf('#');

		if (cut >= 0) {
			path = path.substring(0, cut);
		}

		String[] parts = path.split("/");

		for (int i = 0; i < parts.length - 1; i++) {
			String part = parts[i].toLowerCase(Locale.ROOT);

			if (part.equals("mod") || part.equals("plugin") || part.equals("datapack") || part.equals("shader") || part.equals("resourcepack") || part.equals("modpack") || part.equals("project")) {
				String candidate = parts[i + 1];

				if (SLUG.matcher(candidate).matches()) {
					return candidate;
				}
			}
		}

		return null;
	}

	private static List<Line> parseMarkdown(String markdown) {
		if (markdown == null || markdown.isBlank()) {
			return List.of();
		}

		String text = markdown.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "  ");
		text = BR.matcher(text).replaceAll("\n");
		text = HTML.matcher(text).replaceAll("");
		text = IMAGE.matcher(text).replaceAll("");
		text = LINK.matcher(text).replaceAll("$1");
		text = text.replace("**", "").replace("__", "").replace("~~", "").replace("`", "");
		List<Line> lines = new ArrayList<>();
		boolean codeBlock = false;
		boolean truncated = false;

		for (String rawLine : text.split("\n", -1)) {
			String line = rawLine.trim();

			if (line.startsWith("```")) {
				codeBlock = !codeBlock;
				continue;
			}

			if (line.isEmpty()) {
				continue;
			}

			if (!codeBlock) {
				if (line.matches("^(-{3,}|\\*{3,}|_{3,})$")) {
					continue;
				}

				line = line.replaceFirst("^#{1,6}\\s*", "");
				line = line.replaceFirst("^>\\s*", "");
			}

			boolean bullet = false;

			if (!codeBlock) {
				if (line.matches("^[-*+]\\s+.*")) {
					bullet = true;
					line = line.replaceFirst("^[-*+]\\s+", "");
				} else if (line.matches("^\\d+[.)]\\s+.*")) {
					bullet = true;
					line = line.replaceFirst("^\\d+[.)]\\s+", "");
				}
			}

			line = line.trim();

			if (line.isEmpty()) {
				continue;
			}

			if (line.length() > MAX_LINE_CHARS) {
				line = line.substring(0, MAX_LINE_CHARS - 1).trim() + "…";
			}

			lines.add(new Line(bullet, line));

			if (lines.size() >= MAX_CHANGELOG_LINES) {
				truncated = true;
				break;
			}
		}

		if (truncated) {
			lines.add(new Line(false, "…"));
		}

		return List.copyOf(lines);
	}

	private static String join(JsonObject object, String key) {
		if (!object.has(key) || !object.get(key).isJsonArray()) {
			return "";
		}

		List<String> values = new ArrayList<>();

		for (JsonElement element : object.getAsJsonArray(key)) {
			if (element.isJsonPrimitive()) {
				values.add(element.getAsString());
			}
		}

		if (values.size() > 6) {
			return String.join(", ", values.subList(0, 6)) + " +" + (values.size() - 6) + " more";
		}

		return String.join(", ", values);
	}

	private static long parsePublished(String published) {
		if (published == null || published.isBlank()) {
			return 0L;
		}

		try {
			return Instant.parse(published).toEpochMilli();
		} catch (RuntimeException ignored) {
		}

		try {
			return OffsetDateTime.parse(published).toInstant().toEpochMilli();
		} catch (RuntimeException ignored) {
			return 0L;
		}
	}

	private static String formatDate(String published, long millis) {
		if (millis > 0L) {
			try {
				return DATE_FORMAT.format(Instant.ofEpochMilli(millis));
			} catch (RuntimeException ignored) {
			}
		}

		if (published != null && published.length() >= 10) {
			return published.substring(0, 10);
		}

		return published == null ? "" : published;
	}

	private static String string(JsonObject object, String key, String fallback) {
		return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : fallback;
	}
}
