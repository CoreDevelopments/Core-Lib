package dev.core.api;

import java.util.List;

import dev.core.api.config.ConfigRegistry;
import dev.core.api.event.Events;
import dev.core.api.hud.Hud;
import dev.core.api.keybind.KeybindManager;
import dev.core.api.module.Module;
import dev.core.api.module.ModuleRegistry;
import dev.core.api.notify.Notifier;
import dev.core.api.profile.Profiles;
import dev.core.api.social.Social;
import dev.core.api.theme.ThemeManager;

/**
 * The services that back the public {@link CoreLib} facade.
 *
 * <p>This interface is public only so that the implementation package can
 * install itself. Other mods must not implement or call it. Use
 * {@link CoreLib} instead.
 */
public interface CoreServices {
	ModuleRegistry modules();

	ConfigRegistry configs();

	KeybindManager keybinds();

	Social social();

	ThemeManager themes();

	Notifier notifier();

	Hud hud();

	Profiles profiles();

	Events events();

	CoreLogger logger(String prefix);

	/** Opens the Core Lib menu, or focuses the existing menu. */
	void openMenu();

	/** Opens the Core Lib menu on the settings screen of a module. */
	void openSettings(String moduleId);

	/** Opens the HUD position editor. */
	void openHudEditor();

	/** Registers a module and returns it. */
	Module register(Module module);

	/** @return all registered modules, in registration order. */
	List<Module> modulesList();
}
