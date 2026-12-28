package dev.core.api.module;

/**
 * The {@code corelib} entrypoint.
 *
 * <p>Declare it in {@code fabric.mod.json}:
 * <pre>{@code
 * "entrypoints": {
 *   "corelib": [ "com.example.mymod.MyCoreLibEntrypoint" ]
 * }
 * }</pre>
 *
 * <p>Core Lib calls every entrypoint once on client start and records the
 * declaring mod id for the modules it registers. Mod Menu uses that id to add
 * a Config button for your mod that opens its first module page.
 */
@FunctionalInterface
public interface CoreLibEntrypoint {
	/**
	 * Registers this mod's modules. Called on the client thread, after Core Lib
	 * initialised and before the first client tick.
	 *
	 * @param registry the registry
	 */
	void register(ModuleRegistry registry);
}
