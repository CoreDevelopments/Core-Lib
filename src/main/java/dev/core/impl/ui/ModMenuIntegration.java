package dev.core.impl.ui;

import java.util.LinkedHashMap;
import java.util.Map;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

import dev.core.api.CoreLib;
import dev.core.api.module.Module;

/**
 * Mod Menu entrypoint.
 *
 * <p>Core Lib's own config button opens the shared panel on the All Mods page.
 * Every mod that registers at least one module through the {@code corelib}
 * entrypoint also gets its own Config button. That button opens the same shared
 * panel on the mod's first module page; the All Mods pill and the previous /
 * next module arrows reach its other modules.
 *
 * <p>Mod Menu is an optional dependency: this class is only loaded when Mod
 * Menu itself is installed.
 */
public final class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> new CoreLibScreen(parent, CoreLibScreen.Tab.MODULES);
	}

	@Override
	public Map<String, ConfigScreenFactory<?>> getProvidedConfigScreenFactories() {
		Map<String, ConfigScreenFactory<?>> factories = new LinkedHashMap<>();

		if (!CoreLib.isReady()) {
			return factories;
		}

		for (Module module : CoreLib.modules().all()) {
			String owner = CoreLib.modules().owner(module.id());

			if (owner == null || owner.equals(CoreLib.MOD_ID) || factories.containsKey(owner)) {
				continue;
			}

			String moduleId = module.id();
			factories.put(owner, parent -> new CoreLibScreen(parent, moduleId));
		}

		return factories;
	}
}
