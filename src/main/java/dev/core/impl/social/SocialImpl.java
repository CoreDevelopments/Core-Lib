package dev.core.impl.social;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;

import dev.core.api.CoreLib;
import dev.core.api.social.Social;
import dev.core.impl.util.Io;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Local social data with optional Mojang name lookups. */
public final class SocialImpl implements Social {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib/Social");
	private static final long CACHE_TTL_MS = 24L * 60L * 60L * 1000L;

	private final Map<UUID, Entry> entries = new LinkedHashMap<>();
	private final Map<String, RelationList> lists = new LinkedHashMap<>();
	private final Set<String> teamUsers = new LinkedHashSet<>();
	private final Map<String, CachedName> cache = new LinkedHashMap<>();
	private final Path file = Io.baseDir().resolve("social.json");
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	private boolean network = true;
	private ScheduledFuture<?> pendingSave;

	public SocialImpl() {
		lists.put(FRIEND_LIST, new RelationList(FRIEND_LIST, "Friend", 0xFF58D68D, true));
		lists.put(ENEMY_LIST, new RelationList(ENEMY_LIST, "Enemy", 0xFFFF5C6C, true));
		lists.put(NEUTRAL_LIST, new RelationList(NEUTRAL_LIST, "Neutral", 0xFF8C9BB3, true));
		load();
	}

	// ------------------------------------------------------------------
	// Loading and saving
	// ------------------------------------------------------------------

	private void load() {
		JsonObject json = Io.readObject(file);

		if (json == null) {
			return;
		}

		network = !json.has("network") || json.get("network").getAsBoolean();

		if (json.has("lists") && json.get("lists").isJsonArray()) {
			for (JsonElement element : json.getAsJsonArray("lists")) {
				if (!element.isJsonObject()) {
					continue;
				}

				JsonObject object = element.getAsJsonObject();
				String id = object.has("id") ? object.get("id").getAsString() : "";

				if (id.isBlank()) {
					continue;
				}

				RelationList existing = lists.get(id);
				lists.put(id, new RelationList(
					id,
					object.has("name") ? object.get("name").getAsString() : (existing != null ? existing.name() : id),
					object.has("color") ? object.get("color").getAsInt() : (existing != null ? existing.color() : 0xFF8C9BB3),
					existing != null && existing.builtin()
				));
			}
		}

		if (json.has("entries") && json.get("entries").isJsonArray()) {
			for (JsonElement element : json.getAsJsonArray("entries")) {
				if (!element.isJsonObject()) {
					continue;
				}

				try {
					JsonObject object = element.getAsJsonObject();
					UUID uuid = UUID.fromString(object.get("uuid").getAsString());
					String name = object.has("name") ? object.get("name").getAsString() : "Unknown";
					String listId = object.has("list") ? object.get("list").getAsString() : NEUTRAL_LIST;
					String note = object.has("note") ? object.get("note").getAsString() : "";
					Set<String> tags = new LinkedHashSet<>();

					if (object.has("tags") && object.get("tags").isJsonArray()) {
						for (JsonElement tag : object.getAsJsonArray("tags")) {
							tags.add(tag.getAsString());
						}
					}

					long addedAt = object.has("added_at") ? object.get("added_at").getAsLong() : System.currentTimeMillis();

					if (!lists.containsKey(listId)) {
						listId = NEUTRAL_LIST;
					}

					entries.put(uuid, new Entry(uuid, name, listId, note, Set.copyOf(tags), addedAt));
				} catch (RuntimeException exception) {
					LOGGER.warn("Skipping invalid social entry: {}", exception.getMessage());
				}
			}
		}

		if (json.has("cache") && json.get("cache").isJsonObject()) {
			for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("cache").entrySet()) {
				if (!entry.getValue().isJsonObject()) {
					continue;
				}

				try {
					JsonObject object = entry.getValue().getAsJsonObject();
					cache.put(entry.getKey(), new CachedName(UUID.fromString(object.get("uuid").getAsString()), object.get("name").getAsString(), object.get("at").getAsLong()));
				} catch (RuntimeException ignored) {
				}
			}
		}
	}

	private JsonObject toJson() {
		JsonObject root = new JsonObject();
		root.addProperty("schema", 1);
		root.addProperty("network", network);
		JsonArray listArray = new JsonArray();

		for (RelationList list : lists.values()) {
			JsonObject object = new JsonObject();
			object.addProperty("id", list.id());
			object.addProperty("name", list.name());
			object.addProperty("color", list.color());
			listArray.add(object);
		}

		root.add("lists", listArray);
		JsonArray entryArray = new JsonArray();

		for (Entry entry : entries.values()) {
			JsonObject object = new JsonObject();
			object.addProperty("uuid", entry.uuid().toString());
			object.addProperty("name", entry.name());
			object.addProperty("list", entry.listId());
			object.addProperty("note", entry.note());
			object.addProperty("added_at", entry.addedAt());
			JsonArray tags = new JsonArray();

			for (String tag : entry.tags()) {
				tags.add(tag);
			}

			object.add("tags", tags);
			entryArray.add(object);
		}

		root.add("entries", entryArray);
		JsonObject cacheObject = new JsonObject();

		for (Map.Entry<String, CachedName> cached : cache.entrySet()) {
			JsonObject object = new JsonObject();
			object.addProperty("uuid", cached.getValue().uuid().toString());
			object.addProperty("name", cached.getValue().name());
			object.addProperty("at", cached.getValue().at());
			cacheObject.add(cached.getKey(), object);
		}

		root.add("cache", cacheObject);
		return root;
	}

	@Override
	public void save() {
		if (pendingSave != null) {
			pendingSave.cancel(false);
			pendingSave = null;
		}

		// Serialize here, on the calling thread, so later edits cannot race with the IO write.
		String text = Io.gson().toJson(toJson());
		Io.executor().execute(() -> Io.writeNow(file, text));
	}

	private void saveLater() {
		if (pendingSave != null) {
			pendingSave.cancel(false);
			pendingSave = null;
		}

		// Snapshot now so the IO thread never reads maps that the client thread is editing.
		String text = Io.gson().toJson(toJson());
		pendingSave = Io.executor().schedule(() -> Io.writeNow(file, text), 300L, TimeUnit.MILLISECONDS);
	}

	// ------------------------------------------------------------------
	// Queries
	// ------------------------------------------------------------------

	@Override
	public Relation getRelation(UUID uuid) {
		Entry entry = findEntry(uuid);
		return entry == null ? Relation.NEUTRAL : entry.relation();
	}

	@Override
	public boolean isFriend(UUID uuid) {
		Entry entry = findEntry(uuid);
		return entry != null && FRIEND_LIST.equals(entry.listId());
	}

	@Override
	public boolean isEnemy(UUID uuid) {
		Entry entry = findEntry(uuid);
		return entry != null && ENEMY_LIST.equals(entry.listId());
	}

	@Override
	public int getColor(UUID uuid) {
		Entry entry = findEntry(uuid);
		RelationList list = entry == null ? lists.get(NEUTRAL_LIST) : lists.get(entry.listId());
		return list == null ? 0xFF8C9BB3 : list.color();
	}

	@Override
	public Optional<Entry> entry(UUID uuid) {
		return Optional.ofNullable(findEntry(uuid));
	}

	@Override
	public Optional<Entry> entry(String name) {
		if (name == null || name.isBlank()) {
			return Optional.empty();
		}

		String trimmed = name.trim();

		for (Entry entry : entries.values()) {
			if (entry.name().equalsIgnoreCase(trimmed)) {
				return Optional.of(entry);
			}
		}

		return Optional.empty();
	}

	/** Finds an entry by UUID, then by the online player's name for offline-mode or development UUIDs. */
	@Nullable
	private Entry findEntry(@Nullable UUID uuid) {
		if (uuid == null) {
			return null;
		}

		Entry exact = entries.get(uuid);

		if (exact != null) {
			return exact;
		}

		String online = onlineName(uuid);

		if (online != null) {
			for (Entry candidate : entries.values()) {
				if (candidate.name().equalsIgnoreCase(online)) {
					return candidate;
				}
			}
		}

		return null;
	}

	@Nullable
	private static String onlineName(@Nullable UUID uuid) {
		if (uuid == null) {
			return null;
		}

		try {
			Minecraft minecraft = Minecraft.getInstance();
			ClientPacketListener connection = minecraft == null ? null : minecraft.getConnection();

			if (connection == null) {
				return null;
			}

			PlayerInfo info = connection.getPlayerInfo(uuid);

			if (info == null || info.getProfile() == null) {
				return null;
			}

			String name = info.getProfile().name();
			return name == null || name.isBlank() ? null : name;
		} catch (Throwable throwable) {
			return null;
		}
	}

	@Override
	public List<Entry> entries() {
		return new ArrayList<>(entries.values());
	}

	@Override
	public List<RelationList> lists() {
		return new ArrayList<>(lists.values());
	}

	@Override
	@Nullable
	public RelationList list(String id) {
		return lists.get(id);
	}

	// ------------------------------------------------------------------
	// Lists
	// ------------------------------------------------------------------

	@Override
	public RelationList createList(String name, int color) {
		String base = name == null || name.isBlank() ? "List" : name.trim();
		String id = "custom_" + base.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");

		if (id.equals("custom_")) {
			id = "custom_list";
		}

		String candidate = id;
		int suffix = 2;

		while (lists.containsKey(candidate)) {
			candidate = id + "_" + suffix;
			suffix++;
		}

		RelationList list = new RelationList(candidate, base, color, false);
		lists.put(candidate, list);
		saveLater();
		return list;
	}

	@Override
	public boolean deleteList(String id) {
		RelationList list = lists.get(id);

		if (list == null || list.builtin()) {
			return false;
		}

		lists.remove(id);
		List<Entry> moved = new ArrayList<>();

		for (Entry entry : new ArrayList<>(entries.values())) {
			if (entry.listId().equals(id)) {
				Entry next = new Entry(entry.uuid(), entry.name(), NEUTRAL_LIST, entry.note(), entry.tags(), entry.addedAt());
				entries.put(entry.uuid(), next);
				moved.add(next);
			}
		}

		saveLater();

		for (Entry entry : moved) {
			CoreLib.events().fireSocialChanged(entry, false);
		}

		return true;
	}

	@Override
	public boolean setListColor(String id, int color) {
		RelationList list = lists.get(id);

		if (list == null) {
			return false;
		}

		boolean changed = list.color() != color;
		lists.put(id, new RelationList(list.id(), list.name(), color, list.builtin()));
		saveLater();

		if (changed) {
			fireListChanged(id);
		}

		return true;
	}

	@Override
	public boolean renameList(String id, String name) {
		RelationList list = lists.get(id);

		if (list == null || name == null || name.isBlank()) {
			return false;
		}

		String trimmed = name.trim();
		boolean changed = !list.name().equals(trimmed);
		lists.put(id, new RelationList(list.id(), trimmed, list.color(), list.builtin()));
		saveLater();

		if (changed) {
			fireListChanged(id);
		}

		return true;
	}

	/** Tells listeners about every entry whose list name or color changed. */
	private void fireListChanged(String listId) {
		for (Entry entry : new ArrayList<>(entries.values())) {
			if (entry.listId().equals(listId)) {
				CoreLib.events().fireSocialChanged(entry, false);
			}
		}
	}

	// ------------------------------------------------------------------
	// Entries
	// ------------------------------------------------------------------

	@Override
	public Entry set(UUID uuid, String name, String listId, @Nullable String note, Set<String> tags) {
		if (uuid == null) {
			throw new IllegalArgumentException("uuid must not be null");
		}

		String safeList = lists.containsKey(listId) ? listId : NEUTRAL_LIST;
		String safeName = name == null || name.isBlank() ? "Unknown" : name.trim();
		Entry existing = entries.get(uuid);
		Entry next = new Entry(
			uuid,
			safeName,
			safeList,
			note == null ? "" : note,
			tags == null ? Set.of() : Set.copyOf(tags),
			existing == null ? System.currentTimeMillis() : existing.addedAt()
		);
		entries.put(uuid, next);
		saveLater();
		CoreLib.events().fireSocialChanged(next, false);
		return next;
	}

	@Override
	public boolean setNote(UUID uuid, String note) {
		Entry entry = entries.get(uuid);

		if (entry == null) {
			return false;
		}

		Entry next = new Entry(entry.uuid(), entry.name(), entry.listId(), note == null ? "" : note, entry.tags(), entry.addedAt());
		entries.put(uuid, next);
		saveLater();
		CoreLib.events().fireSocialChanged(next, false);
		return true;
	}

	@Override
	public boolean remove(UUID uuid) {
		Entry removed = entries.remove(uuid);

		if (removed == null) {
			return false;
		}

		saveLater();
		CoreLib.events().fireSocialChanged(removed, true);
		return true;
	}

	// ------------------------------------------------------------------
	// Name resolution
	// ------------------------------------------------------------------

	@Override
	public CompletableFuture<Optional<UUID>> resolve(String name) {
		return lookup(name).thenApply(found -> found.map(Resolved::uuid));
	}

	private CompletableFuture<Optional<Resolved>> lookup(String name) {
		if (name == null || name.isBlank()) {
			return CompletableFuture.completedFuture(Optional.empty());
		}

		String trimmed = name.trim();
		Optional<Resolved> offline = offlineLookup(trimmed);

		if (offline.isPresent()) {
			return CompletableFuture.completedFuture(offline);
		}

		if (!network) {
			return CompletableFuture.completedFuture(Optional.empty());
		}

		String key = trimmed.toLowerCase(Locale.ROOT);
		CachedName cached = cache.get(key);

		if (cached != null && System.currentTimeMillis() - cached.at() < CACHE_TTL_MS) {
			return CompletableFuture.completedFuture(Optional.of(new Resolved(cached.uuid(), cached.name())));
		}

		if (!trimmed.matches("[A-Za-z0-9_]{1,16}")) {
			return CompletableFuture.completedFuture(Optional.empty());
		}

		CompletableFuture<Optional<Resolved>> result = new CompletableFuture<>();
		Minecraft minecraft = Minecraft.getInstance();

		CompletableFuture.supplyAsync(() -> fetchMojang(trimmed), Io.executor()).whenComplete((found, error) -> {
			if (error != null) {
				LOGGER.warn("Mojang lookup failed for {}: {}", trimmed, error.getMessage());
			}

			Optional<Resolved> value = found == null ? Optional.empty() : found;
			minecraft.execute(() -> {
				// Cache changes stay on the client thread, so saving never races with a lookup.
				if (value.isPresent()) {
					Resolved resolved = value.get();
					cache.put(key, new CachedName(resolved.uuid(), resolved.name(), System.currentTimeMillis()));
					saveLater();
				}

				result.complete(value);
			});
		});

		return result;
	}

	private Optional<Resolved> offlineLookup(String name) {
		try {
			Minecraft minecraft = Minecraft.getInstance();
			ClientPacketListener connection = minecraft == null ? null : minecraft.getConnection();

			if (connection == null) {
				return Optional.empty();
			}

			PlayerInfo info = connection.getPlayerInfoIgnoreCase(name);

			if (info == null || info.getProfile() == null) {
				return Optional.empty();
			}

			String canonical = info.getProfile().name();
			return Optional.of(new Resolved(info.getProfile().id(), canonical == null || canonical.isBlank() ? name : canonical));
		} catch (Throwable throwable) {
			return Optional.empty();
		}
	}

	private Optional<Resolved> fetchMojang(String name) {
		try {
			String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8);
			HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create("https://api.mojang.com/users/profiles/minecraft/" + encoded))
				.timeout(Duration.ofSeconds(6))
				.header("User-Agent", "CoreLib/1.0 (Minecraft client mod)")
				.GET()
				.build();
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

			if (response.statusCode() != 200) {
				return Optional.empty();
			}

			JsonObject object = JsonParser.parseString(response.body()).getAsJsonObject();
			String rawId = object.get("id").getAsString();
			UUID uuid = fromUndashed(rawId);
			String resolvedName = object.has("name") ? object.get("name").getAsString() : name;
			return Optional.of(new Resolved(uuid, resolvedName));
		} catch (Exception exception) {
			LOGGER.warn("Mojang lookup error for {}: {}", name, exception.getMessage());
			return Optional.empty();
		}
	}

	private static UUID fromUndashed(String value) {
		String hex = value.replace("-", "");

		if (hex.length() != 32) {
			throw new IllegalArgumentException("Bad UUID from Mojang: " + value);
		}

		return new UUID(Long.parseUnsignedLong(hex.substring(0, 16), 16), Long.parseUnsignedLong(hex.substring(16), 16));
	}

	@Override
	public void addByName(String name, String listId, Consumer<Entry> callback) {
		Consumer<Entry> result = callback == null ? entry -> { } : callback;

		lookup(name).whenComplete((foundOpt, error) -> {
			try {
				if (error != null) {
					LOGGER.warn("Could not look up player '{}': {}", name, error.getMessage());
				}

				Optional<Resolved> found = foundOpt == null ? Optional.empty() : foundOpt;

				if (found.isEmpty()) {
					CoreLib.notify(dev.core.api.notify.NotificationType.WARNING, "Player not found", "Could not resolve '" + name + "'. Check the name or the network setting.");
					result.accept(null);
					return;
				}

				Resolved resolved = found.get();
				// Store the Minecraft account name (IGN), not the letters the player typed.
				String displayName = resolved.name() == null || resolved.name().isBlank() ? (name == null ? "Unknown" : name.trim()) : resolved.name();
				String live = onlineName(resolved.uuid());

				if (live != null) {
					displayName = live;
				}

				Entry existing = entries.get(resolved.uuid());
				String note = existing == null ? "" : existing.note();
				Set<String> tags = existing == null ? Set.of() : existing.tags();
				Entry entry = set(resolved.uuid(), displayName, listId, note, tags);
				LOGGER.info("Added {} ({}) to {}", entry.name(), entry.uuid(), entry.listId());
				result.accept(entry);
			} catch (Throwable throwable) {
				LOGGER.warn("Could not add player '{}': {}", name, throwable.toString());

				try {
					result.accept(null);
				} catch (Throwable ignored) {
				}
			}
		});
	}

	// ------------------------------------------------------------------
	// Import and export
	// ------------------------------------------------------------------

	@Override
	public String exportText() {
		return toJson().toString();
	}

	@Override
	public boolean importText(String text) {
		try {
			JsonElement element = JsonParser.parseString(text);

			if (!element.isJsonObject()) {
				return false;
			}

			JsonObject json = element.getAsJsonObject();

			if (!(json.has("lists") && json.get("lists").isJsonArray()) && !(json.has("entries") && json.get("entries").isJsonArray())) {
				return false;
			}

			Set<String> changedLists = new LinkedHashSet<>();

			if (json.has("lists") && json.get("lists").isJsonArray()) {
				for (JsonElement listElement : json.getAsJsonArray("lists")) {
					if (!listElement.isJsonObject()) {
						continue;
					}

					JsonObject object = listElement.getAsJsonObject();
					String id = object.has("id") ? object.get("id").getAsString() : "";

					if (id.isBlank()) {
						continue;
					}

					RelationList existing = lists.get(id);

					if (existing != null && existing.builtin()) {
						RelationList next = new RelationList(id, object.has("name") ? object.get("name").getAsString() : existing.name(), object.has("color") ? object.get("color").getAsInt() : existing.color(), true);
						lists.put(id, next);

						if (!next.name().equals(existing.name()) || next.color() != existing.color()) {
							changedLists.add(id);
						}
					} else if (existing == null) {
						lists.put(id, new RelationList(id, object.has("name") ? object.get("name").getAsString() : id, object.has("color") ? object.get("color").getAsInt() : 0xFF8C9BB3, false));
					}
				}
			}

			if (json.has("entries") && json.get("entries").isJsonArray()) {
				for (JsonElement entryElement : json.getAsJsonArray("entries")) {
					if (!entryElement.isJsonObject()) {
						continue;
					}

					try {
						JsonObject object = entryElement.getAsJsonObject();
						UUID uuid = UUID.fromString(object.get("uuid").getAsString());
						String listId = object.has("list") ? object.get("list").getAsString() : NEUTRAL_LIST;

						if (!lists.containsKey(listId)) {
							listId = NEUTRAL_LIST;
						}

						Set<String> tags = new LinkedHashSet<>();

						if (object.has("tags") && object.get("tags").isJsonArray()) {
							for (JsonElement tag : object.getAsJsonArray("tags")) {
								tags.add(tag.getAsString());
							}
						}

						Entry next = new Entry(
							uuid,
							object.has("name") ? object.get("name").getAsString() : "Unknown",
							listId,
							object.has("note") ? object.get("note").getAsString() : "",
							Set.copyOf(tags),
							object.has("added_at") ? object.get("added_at").getAsLong() : System.currentTimeMillis()
						);
						entries.put(uuid, next);
						CoreLib.events().fireSocialChanged(next, false);
					} catch (RuntimeException exception) {
						LOGGER.warn("Skipping invalid imported entry: {}", exception.getMessage());
					}
				}
			}

			saveLater();

			for (String id : changedLists) {
				fireListChanged(id);
			}

			return true;
		} catch (RuntimeException exception) {
			LOGGER.warn("Invalid social import: {}", exception.getMessage());
			return false;
		}
	}

	@Override
	public boolean networkLookupEnabled() {
		return network;
	}

	@Override
	public void setNetworkLookupEnabled(boolean enabled) {
		network = enabled;
		saveLater();
	}

	@Override
	public int count() {
		return entries.size();
	}

	@Override
	public void registerTeamUser(String moduleId) {
		if (moduleId == null) {
			return;
		}

		String id = moduleId.trim();

		if (id.isEmpty()) {
			return;
		}

		teamUsers.add(id);
	}

	@Override
	public List<String> teamUsers() {
		return List.copyOf(teamUsers);
	}

	private record Resolved(UUID uuid, String name) {
	}

	private record CachedName(UUID uuid, String name, long at) {
	}
}
