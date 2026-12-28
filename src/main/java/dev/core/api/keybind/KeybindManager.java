package dev.core.api.keybind;

import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

/**
 * The central keybind registry.
 *
 * <p>Binds declared with {@link dev.core.api.config.ConfigBuilder#keybind(String, int)}
 * are registered automatically. Binds without a config setting can be added with
 * {@link #register(String, String, String, Bind)}.
 *
 * <p>Register binds while the {@code corelib} entrypoint runs and before Minecraft starts: those binds appear in
 * Minecraft Controls and stay in sync with the Core Lib GUI. A bind registered after Minecraft has started still
 * works in Core Lib but gets no Controls row.
 */
public interface KeybindManager {
	/**
	 * Registers a bind.
	 *
	 * @param moduleId    the owning module
	 * @param id          the bind id
	 * @param name        the display name
	 * @param defaultBind the default bind
	 * @return the registered bind
	 */
	Keybind register(String moduleId, String id, String name, Bind defaultBind);

	/**
	 * Registers a bind with an activation mode and context.
	 *
	 * @return the registered bind
	 */
	Keybind register(String moduleId, String id, String name, Bind defaultBind, Keybind.Activation activation, Keybind.Context context);

	/** @return the bind with this module and id, if present */
	Optional<Keybind> find(String moduleId, String id);

	/** @return all binds */
	List<Keybind> all();

	/** @return all binds of one module */
	List<Keybind> forModule(String moduleId);

	/** @return other binds with the same combo */
	List<Keybind> conflictsOf(Keybind bind);

	/** @return true when this bind conflicts with another one */
	boolean hasConflict(Keybind bind);

	/** Saves all binds now. */
	void save();

	/** Reloads bind data from disk. */
	void reload();

	/** @return an export string for clipboard or file */
	String exportText();

	/**
	 * Imports binds from {@link #exportText()}.
	 *
	 * @param text the text
	 * @return true when at least one bind was applied
	 */
	boolean importText(String text);

	/** @return true when binds are mirrored into vanilla Controls */
	boolean mirrorInVanilla();

	/**
	 * Turns vanilla Controls mirroring on or off. Turning it on pushes every registered bind into vanilla Controls;
	 * turning it off unbinds the mirror entries and stops syncing. Rebinds made in either place sync to the other.
	 */
	void setMirrorInVanilla(boolean mirror);

	/** @return the number of registered binds */
	int count();

	/** @return the last capture request, or {@code null} */
	@Nullable
	Keybind capturing();

	/** Sets the bind that is currently waiting for a key press, or {@code null}. */
	void setCapturing(@Nullable Keybind bind);
}
