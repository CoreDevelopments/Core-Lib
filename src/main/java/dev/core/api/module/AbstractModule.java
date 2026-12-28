package dev.core.api.module;

import dev.core.api.config.Config;
import dev.core.api.config.ConfigBuilder;
import org.jetbrains.annotations.Nullable;

/**
 * A convenience base class that builds the config from {@link #configure(ConfigBuilder)}.
 *
 * <pre>{@code
 * public final class MyModule extends AbstractModule {
 *     public MyModule() {
 *         super(ModuleDescriptor.of("my_feature", "My Feature").build());
 *     }
 *
 *     @Override
 *     protected void configure(ConfigBuilder builder) {
 *         builder.category("General")
 *             .toggle("enabled_in_gui", true)
 *             .slider("strength", 1.0, 0.0, 2.0);
 *     }
 * }
 * }</pre>
 */
public abstract class AbstractModule implements Module {
	private final ModuleDescriptor descriptor;
	@Nullable
	private volatile Config config;

	protected AbstractModule(ModuleDescriptor descriptor) {
		this.descriptor = descriptor;
	}

	@Override
	public final ModuleDescriptor descriptor() {
		return descriptor;
	}

	/**
	 * Declares this module's settings. Called once, on the client thread, after
	 * Core Lib initialised.
	 *
	 * @param builder the builder
	 */
	protected void configure(ConfigBuilder builder) {
	}

	@Override
	public final Config config() {
		Config current = config;

		if (current == null) {
			synchronized (this) {
				current = config;

				if (current == null) {
					ConfigBuilder builder = ConfigBuilder.create(descriptor.id());
					configure(builder);
					current = builder.build();
					config = current;
				}
			}
		}

		return current;
	}
}
