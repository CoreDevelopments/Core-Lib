package dev.core.api;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.core.api.config.ConfigRegistry;
import dev.core.api.event.Events;
import dev.core.api.hud.Hud;
import dev.core.api.keybind.KeybindManager;
import dev.core.api.module.Module;
import dev.core.api.module.ModuleRegistry;
import dev.core.api.notify.NotificationType;
import dev.core.api.notify.Notifier;
import dev.core.api.profile.Profiles;
import dev.core.api.social.Social;
import dev.core.api.theme.ThemeManager;

/**
 * The entry point of the Core Lib public API.
 *
 * <p>Other mods compile against this package only. The implementation lives in
 * {@code dev.core.impl} and is never referenced by module code.
 *
 * <h2>Quick start</h2>
 * <pre>{@code
 * public final class MyMod implements CoreLibEntrypoint {
 *     @Override
 *     public void register(ModuleRegistry registry) {
 *         registry.register(new MyModule());
 *     }
 * }
 * }</pre>
 * and in {@code fabric.mod.json}:
 * <pre>{@code "entrypoints": { "corelib": [ "com.example.MyMod" ] }}</pre>
 *
 * <h2>Guarding mixins</h2>
 * <pre>{@code
 * @Inject(method = "render", at = @At("HEAD"), cancellable = true)
 * private void corelib$render(...) {
 *     if (CoreLib.isEnabled("my_feature")) return;
 *     ...
 * }
 * }</pre>
 * or use {@link dev.core.api.module.ModuleGuard#runIfEnabled(String, Runnable)}.
 */
public final class CoreLib {
	/** The Fabric mod id of Core Lib. */
	public static final String MOD_ID = "core-lib";

	/** Semantic API major version. Bumped on breaking API changes. */
	public static final int API_VERSION = 1;

	/** Human readable semantic version of the API. */
	public static final String API_VERSION_STRING = "1.0.0";

	private static volatile @Nullable CoreServices services;
	private static final List<Module> EARLY_MODULES = new ArrayList<>();

	private CoreLib() {
	}

	/**
	 * Installs the implementation. Called once by {@code dev.core.impl.CoreLibImpl}.
	 *
	 * <p>Internal API. Do not call from a module.
	 */
	public static void install(CoreServices coreServices) {
		if (services != null) {
			throw new IllegalStateException("Core Lib services are already installed");
		}

		services = coreServices;

		synchronized (EARLY_MODULES) {
			for (Module module : EARLY_MODULES) {
				coreServices.register(module);
			}

			EARLY_MODULES.clear();
		}
	}

	/** @return true after Core Lib has initialised. */
	public static boolean isReady() {
		return services != null;
	}

	/**
	 * Registers a module at init time. Prefer the {@code corelib} entrypoint so
	 * that load order is deterministic.
	 *
	 * @param module the module to register
	 */
	public static void register(Module module) {
		CoreServices current = services;

		if (current == null) {
			synchronized (EARLY_MODULES) {
				EARLY_MODULES.add(module);
			}
		} else {
			current.register(module);
		}
	}

	/**
	 * Fast check used by other mods' mixins.
	 *
	 * <p>The read is a slot lookup and a volatile boolean array read. It does not
	 * allocate and it is safe to call from the render thread. It returns
	 * {@code false} before Core Lib is ready and for unknown module ids, so a
	 * mixin never runs before its module registered.
	 *
	 * @param moduleId the module id, for example {@code "my_feature"}
	 * @return true when the module is enabled and has no error
	 */
	public static boolean isEnabled(String moduleId) {
		CoreServices current = services;
		return current != null && current.modules().isEnabled(moduleId);
	}

	/**
	 * Registers a module through the service layer. Same as {@link #register(Module)}.
	 *
	 * @param module the module
	 * @return the registered module
	 */
	public static Module registerAndGet(Module module) {
		register(module);
		return module;
	}

	/** @return the module registry */
	public static ModuleRegistry modules() {
		return require().modules();
	}

	/** @return the config registry */
	public static ConfigRegistry configs() {
		return require().configs();
	}

	/** @return the keybind manager */
	public static KeybindManager keybinds() {
		return require().keybinds();
	}

	/** @return the social manager */
	public static Social social() {
		return require().social();
	}

	/** @return the theme manager */
	public static ThemeManager themes() {
		return require().themes();
	}

	/** @return the notifier */
	public static Notifier notifier() {
		return require().notifier();
	}

	/** @return the HUD manager */
	public static Hud hud() {
		return require().hud();
	}

	/** @return the profile manager */
	public static Profiles profiles() {
		return require().profiles();
	}

	/** @return the shared event bus */
	public static Events events() {
		return require().events();
	}

	/**
	 * Creates a prefixed logger for a module.
	 *
	 * @param prefix the module id
	 * @return a logger that writes {@code [Core Lib/<prefix>] ...}
	 */
	public static CoreLogger logger(String prefix) {
		return require().logger(prefix);
	}

	/** Opens the Core Lib menu. */
	public static void openMenu() {
		require().openMenu();
	}

	/**
	 * Opens the settings screen of a module.
	 *
	 * @param moduleId the module id
	 */
	public static void openSettings(String moduleId) {
		require().openSettings(moduleId);
	}

	/** Opens the drag and drop HUD editor. */
	public static void openHudEditor() {
		require().openHudEditor();
	}

	/**
	 * Shows a toast notification.
	 *
	 * @param type    info, success, warning or error
	 * @param title   short title
	 * @param message the body text
	 */
	public static void notify(NotificationType type, String title, String message) {
		require().notifier().show(type, title, message);
	}

	private static CoreServices require() {
		CoreServices current = services;

		if (current == null) {
			throw new IllegalStateException("Core Lib is not initialised yet. Call this after the client entrypoint ran.");
		}

		return current;
	}

	/** Internal helper used by the implementation on first tick. */
	@Nullable
	static CoreServices peekServices() {
		return services;
	}

	/** Prefix used by the fallback logger. */
	static Logger fallbackLogger(String prefix) {
		return LoggerFactory.getLogger(MOD_ID + "/" + prefix);
	}
}
