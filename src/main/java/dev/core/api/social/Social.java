package dev.core.api.social;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

/**
 * The local social manager.
 *
 * <p>Every entry stores a UUID, the last known name, a list (Friend, Enemy,
 * Neutral or a custom list), a note, tags and the date it was added. Data stays
 * on this computer. The only network traffic is the optional Mojang name to
 * UUID lookup.
 *
 * <p>Example use in a nametag or outline module:
 * <pre>{@code
 * int color = Social.getColor(uuid);
 * boolean friend = Social.isFriend(uuid);
 * boolean enemy = Social.isEnemy(uuid);
 * }</pre>
 */
public interface Social {
	/** The built in relation of an entry. */
	enum Relation {
		FRIEND,
		ENEMY,
		NEUTRAL,
		CUSTOM
	}

	/**
	 * One person.
	 *
	 * @param uuid    the player UUID
	 * @param name    the last known name
	 * @param listId  the list id
	 * @param note    an optional note
	 * @param tags    optional tags
	 * @param addedAt epoch millis
	 */
	record Entry(UUID uuid, String name, String listId, String note, Set<String> tags, long addedAt) {
		/** @return the built in relation, or CUSTOM for a user list */
		public Relation relation() {
			return switch (listId) {
				case FRIEND_LIST -> Relation.FRIEND;
				case ENEMY_LIST -> Relation.ENEMY;
				case NEUTRAL_LIST -> Relation.NEUTRAL;
				default -> Relation.CUSTOM;
			};
		}
	}

	/**
	 * A relation list with a name and a color.
	 *
	 * @param id      the list id
	 * @param name    the display name
	 * @param color   the ARGB color
	 * @param builtin true for Friend, Enemy and Neutral
	 */
	record RelationList(String id, String name, int color, boolean builtin) {
	}

	String FRIEND_LIST = "friend";
	String ENEMY_LIST = "enemy";
	String NEUTRAL_LIST = "neutral";

	/**
	 * Looks the player up by UUID. When no entry has that UUID, the player's
	 * online name is checked too, so friends added by their Minecraft name still
	 * match offline-mode or development UUIDs.
	 *
	 * @param uuid the player
	 * @return the relation
	 */
	Relation getRelation(UUID uuid);

	/** @return true for a Friend, matching by UUID or by the player's online name */
	boolean isFriend(UUID uuid);

	/** @return true for an Enemy, matching by UUID or by the player's online name */
	boolean isEnemy(UUID uuid);

	/**
	 * @param uuid the player
	 * @return the ARGB color of the list, or neutral grey when unknown
	 */
	int getColor(UUID uuid);

	/** @return the entry for a player, matched by UUID or by the player's online name */
	Optional<Entry> entry(UUID uuid);

	/** @return the entry for a last known name, case insensitive */
	Optional<Entry> entry(String name);

	/**
	 * @param name the last known player name, case insensitive
	 * @return the relation for that name
	 */
	default Relation getRelation(String name) {
		return entry(name).map(Entry::relation).orElse(Relation.NEUTRAL);
	}

	/**
	 * @param name the last known player name, case insensitive
	 * @return true for a Friend
	 */
	default boolean isFriend(String name) {
		return getRelation(name) == Relation.FRIEND;
	}

	/**
	 * @param name the last known player name, case insensitive
	 * @return true for an Enemy
	 */
	default boolean isEnemy(String name) {
		return getRelation(name) == Relation.ENEMY;
	}

	/**
	 * @param name the last known player name, case insensitive
	 * @return the ARGB color of the list, or neutral grey when unknown
	 */
	default int getColor(String name) {
		Optional<Entry> found = entry(name);

		if (found.isEmpty()) {
			return 0xFF8C9BB3;
		}

		RelationList owner = list(found.get().listId());
		return owner == null ? 0xFF8C9BB3 : owner.color();
	}

	/** @return every entry */
	List<Entry> entries();

	/** @return every list, built in first */
	List<RelationList> lists();

	/** @return the list with this id, or {@code null} */
	@Nullable
	RelationList list(String id);

	/**
	 * Creates a custom list.
	 *
	 * @param name  the display name
	 * @param color the ARGB color
	 * @return the list
	 */
	RelationList createList(String name, int color);

	/** Deletes a custom list. Entries move to Neutral. */
	boolean deleteList(String id);

	/** Changes a list color. */
	boolean setListColor(String id, int color);

	/** Changes a list name. Built in lists keep their id. */
	boolean renameList(String id, String name);

	/**
	 * Adds or updates an entry.
	 *
	 * @param uuid   the player
	 * @param name   the last known name
	 * @param listId the target list
	 * @param note   an optional note
	 * @param tags   optional tags
	 * @return the stored entry
	 */
	Entry set(UUID uuid, String name, String listId, @Nullable String note, Set<String> tags);

	/** Updates only the note. */
	boolean setNote(UUID uuid, String note);

	/** Removes an entry. */
	boolean remove(UUID uuid);

	/**
	 * Resolves a name to a UUID through the Mojang API, with a timeout and an
	 * offline fallback that searches online players and the tab list.
	 *
	 * <p>The future completes on the client thread.
	 *
	 * @param name the player name
	 * @return the UUID, if found
	 */
	CompletableFuture<Optional<UUID>> resolve(String name);

	/**
	 * Resolves a name to the player's Minecraft account and stores that account's
	 * UUID and canonical in-game name (IGN) in the list. An existing entry for
	 * the same account keeps its note and tags and moves to the new list. The
	 * callback runs on the client thread.
	 *
	 * @param name     the player name (IGN), any letter case
	 * @param listId   the target list
	 * @param callback receives the new entry, or {@code null} when the name was not found
	 */
	void addByName(String name, String listId, Consumer<Entry> callback);

	/** @return a text export of every list and entry */
	String exportText();

	/** Imports text from {@link #exportText()}. */
	boolean importText(String text);

	/** @return true when Mojang name lookups are allowed */
	boolean networkLookupEnabled();

	/** Turns Mojang name lookups on or off. */
	void setNetworkLookupEnabled(boolean enabled);

	/**
	 * Saves now. Call it on the client thread: the JSON snapshot is taken here and
	 * the file is written on the IO thread.
	 */
	void save();

	/** @return the number of stored entries */
	int count();

	/**
	 * Marks a module as a user of teams. Teams are the custom lists of the social
	 * manager; registered modules appear on the Social page under "Used by". Call
	 * this once, for example in the module constructor or {@code onEnable()}.
	 *
	 * @param moduleId a module id registered with Core Lib
	 */
	void registerTeamUser(String moduleId);

	/** @return every registered module id that uses teams, in registration order */
	List<String> teamUsers();
}
