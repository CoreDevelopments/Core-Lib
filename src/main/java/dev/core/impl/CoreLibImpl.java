package dev.core.impl;

import java.util.List;
import java.util.Map;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.core.api.CoreLib;
import dev.core.api.CoreLogger;
import dev.core.api.CoreServices;
import dev.core.api.config.ConfigRegistry;
import dev.core.api.event.Events;
import dev.core.api.hud.Hud;
import dev.core.api.keybind.Bind;
import dev.core.api.keybind.Keybind;
import dev.core.api.keybind.KeybindManager;
import dev.core.api.module.CoreLibEntrypoint;
import dev.core.api.module.Module;
import dev.core.api.module.ModuleRegistry;
import dev.core.api.notify.NotificationType;
import dev.core.api.notify.Notifier;
import dev.core.api.profile.Profiles;
import dev.core.api.social.Social;
import dev.core.api.theme.ThemeManager;
import dev.core.impl.changelog.ChangelogManager;
import dev.core.impl.config.ConfigRegistryImpl;
import dev.core.impl.hud.HudManagerImpl;
import dev.core.impl.keybind.KeybindDispatcher;
import dev.core.impl.keybind.KeybindManagerImpl;
import dev.core.impl.module.ModuleRegistryImpl;
import dev.core.impl.notify.NotifierImpl;
import dev.core.impl.profile.ProfilesImpl;
import dev.core.impl.social.SocialImpl;
import dev.core.impl.theme.ThemeManagerImpl;
import dev.core.impl.ui.UiBridge;

/** The service implementation behind {@link CoreLib}. */
public final class CoreLibImpl implements CoreServices {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib");

	private final Events events = new Events();
	private final ThemeManagerImpl themes = new ThemeManagerImpl();
	private final NotifierImpl notifier = new NotifierImpl();
	private final HudManagerImpl hud = new HudManagerImpl();
	private final KeybindManagerImpl keybinds = new KeybindManagerImpl();
	private final ConfigRegistryImpl configs = new ConfigRegistryImpl(keybinds);
	private final ModuleRegistryImpl modules = new ModuleRegistryImpl(configs, events, notifier);
	private final SocialImpl social = new SocialImpl();
	private final ProfilesImpl profiles = new ProfilesImpl(configs, modules, keybinds);
	private final KeybindDispatcher dispatcher = new KeybindDispatcher(keybinds);
	private final CoreLogger coreLogger = CoreLogger.forModule("corelib");
	private static volatile @Nullable CoreLibImpl instance;

	private @Nullable ClientLevel lastLevel;
	private int pollTimer;

	public CoreLibImpl() {
		instance = this;
	}

	/** @return the installed implementation, for UI code */
	public static @Nullable CoreLibImpl get() {
		return instance;
	}

	/** Called right after {@link CoreLib#install(CoreServices)}. */
	public void init() {
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(CoreLib.MOD_ID, "hud"), this::renderHud);
		registerCoreKeybinds();
		ChangelogManager.init();
		registerEntrypoints();
		modules.finishSetup();

		coreLogger.info("Core Lib ready: {} modules, {} configs, {} keybinds, {} HUD widgets",
			modules.count(), configs.count(), keybinds.count(), hud.widgets().size());
	}

	private void registerCoreKeybinds() {
		// The GUI keybind is the only built-in keybind. Add-on modules can still register their own.
		Keybind openMenu = keybinds.register("corelib", "open_menu", "Open Core Lib Menu", Bind.key(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT), Keybind.Activation.PRESS, Keybind.Context.IN_GAME);
		openMenu.setDescription("Opens the Core Lib menu. Synced with Minecraft Controls.");
		openMenu.addListener(new Keybind.Listener() {
			@Override
			public void onPress() {
				openMenu();
			}
		});
	}

	private void registerEntrypoints() {
		try {
			for (EntrypointContainer<CoreLibEntrypoint> container : FabricLoader.getInstance().getEntrypointContainers("corelib", CoreLibEntrypoint.class)) {
				String owner = container.getProvider().getMetadata().getId();
				int before = modules.count();
				modules.setRegistrationOwner(owner);

				try {
					CoreLibEntrypoint entrypoint = container.getEntrypoint();
					entrypoint.register(modules);
				} catch (Throwable throwable) {
					LOGGER.error("The corelib entrypoint of '{}' failed. Its modules are not registered.", owner, throwable);
					notifier.show(NotificationType.ERROR, "Module registration failed", owner + " could not register with Core Lib.");
				} finally {
					modules.setRegistrationOwner(null);
				}

				LOGGER.info("The corelib entrypoint of '{}' registered {} module(s)", owner, modules.count() - before);
			}
		} catch (Throwable throwable) {
			LOGGER.error("Could not load corelib entrypoints", throwable);
		}
	}

	/** Runs once per client tick. */
	public void tick() {
		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.level != lastLevel) {
			ClientLevel previous = lastLevel;
			lastLevel = minecraft.level;

			if (previous != null) {
				modules.onWorldLeave();
			}

			if (minecraft.level != null) {
				modules.onWorldJoin(minecraft.level);
			}
		}

		modules.tick();
		dispatcher.tick();
		ChangelogManager.tick();

		if (++pollTimer >= 20) {
			pollTimer = 0;
			configs.pollFileChanges();
		}
	}

	private void renderHud(GuiGraphics graphics, DeltaTracker delta) {
		hud.render(graphics, delta);
		modules.renderHud(graphics, delta);
		// Toasts are drawn by the Dear ImGui overlay (ToastRenderer).
	}

	/** Reloads client resources and clears reload badges when it finishes. */
	public void reloadResources() {
		Minecraft minecraft = Minecraft.getInstance();
		coreLogger.info("Reloading resources");
		minecraft.reloadResourcePacks().whenComplete((ignored, error) -> minecraft.execute(() -> {
			for (String id : modules.ids()) {
				modules.clearReloadPending(id);
			}

			if (error != null) {
				coreLogger.error("Resource reload failed", error);
				CoreLib.notify(NotificationType.ERROR, "Reload failed", String.valueOf(error.getMessage()));
			} else {
				CoreLib.notify(NotificationType.SUCCESS, "Resources reloaded", "All modules are up to date");
			}
		}));
	}

	/** Registers the {@code /corelib} client command. */
	public void registerCommands(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		SuggestionProvider<FabricClientCommandSource> moduleSuggestions = (context, builder) -> {
			for (String id : modules.ids()) {
				builder.suggest(id);
			}

			return builder.buildFuture();
		};
		SuggestionProvider<FabricClientCommandSource> profileSuggestions = (context, builder) -> {
			for (Profiles.Profile profile : profiles.global()) {
				builder.suggest(profile.name());
			}

			return builder.buildFuture();
		};
		SuggestionProvider<FabricClientCommandSource> listSuggestions = (context, builder) -> {
			for (Social.RelationList list : social.lists()) {
				builder.suggest(list.id());
			}

			return builder.buildFuture();
		};

		dispatcher.register(ClientCommandManager.literal("corelib")
			.executes(context -> {
				openMenu();
				return 1;
			})
			.then(ClientCommandManager.literal("toggle")
				.then(ClientCommandManager.argument("module", StringArgumentType.word())
					.suggests(moduleSuggestions)
					.executes(context -> {
						String moduleId = StringArgumentType.getString(context, "module");
						FabricClientCommandSource source = context.getSource();

						if (!modules.isRegistered(moduleId)) {
							source.sendFeedback(Component.literal("Unknown module: " + moduleId));
							return 0;
						}

						boolean enabled = modules.toggle(moduleId);
						String name = modules.descriptor(moduleId).name();
						source.sendFeedback(Component.literal(name + (enabled ? " enabled" : " disabled")));
						return 1;
					})))
			.then(ClientCommandManager.literal("reload")
				.executes(context -> {
					reloadResources();
					context.getSource().sendFeedback(Component.literal("Reloading resources..."));
					return 1;
				}))
			.then(ClientCommandManager.literal("profile")
				.then(ClientCommandManager.literal("list")
					.executes(context -> {
						if (profiles.global().isEmpty()) {
							context.getSource().sendFeedback(Component.literal("No global profiles saved."));
						} else {
							StringBuilder names = new StringBuilder();

							for (Profiles.Profile profile : profiles.global()) {
								if (!names.isEmpty()) {
									names.append(", ");
								}

								names.append(profile.name());
							}

							context.getSource().sendFeedback(Component.literal("Profiles: " + names));
						}

						return 1;
					}))
				.then(ClientCommandManager.literal("save")
					.then(ClientCommandManager.argument("name", StringArgumentType.greedyString())
						.executes(context -> {
							String name = StringArgumentType.getString(context, "name");
							profiles.saveGlobal(name);
							context.getSource().sendFeedback(Component.literal("Saved profile '" + name + "'"));
							return 1;
						})))
				.then(ClientCommandManager.literal("load")
					.then(ClientCommandManager.argument("name", StringArgumentType.greedyString())
						.suggests(profileSuggestions)
						.executes(context -> {
							String name = StringArgumentType.getString(context, "name");
							boolean applied = profiles.applyGlobal(name);
							context.getSource().sendFeedback(Component.literal(applied ? "Loaded profile '" + name + "'" : "Profile not found: " + name));
							return applied ? 1 : 0;
						}))))
			.then(ClientCommandManager.literal("social")
				.then(ClientCommandManager.literal("list")
					.executes(context -> {
						if (social.entries().isEmpty()) {
							context.getSource().sendFeedback(Component.literal("Social list is empty."));
						}

						for (Social.Entry entry : social.entries()) {
							Social.RelationList list = social.list(entry.listId());
							context.getSource().sendFeedback(Component.literal(entry.name() + " - " + (list == null ? entry.listId() : list.name()) + (entry.note().isBlank() ? "" : " (" + entry.note() + ")")));
						}

						return 1;
					}))
				.then(ClientCommandManager.literal("add")
					.then(ClientCommandManager.argument("name", StringArgumentType.word())
						.suggests(tabListSuggestions())
						.executes(context -> socialAdd(context.getSource(), StringArgumentType.getString(context, "name"), Social.FRIEND_LIST))
						.then(ClientCommandManager.argument("list", StringArgumentType.word())
							.suggests(listSuggestions)
							.executes(context -> socialAdd(context.getSource(), StringArgumentType.getString(context, "name"), StringArgumentType.getString(context, "list"))))))
				.then(ClientCommandManager.literal("remove")
					.then(ClientCommandManager.argument("name", StringArgumentType.word())
						.executes(context -> {
							String name = StringArgumentType.getString(context, "name");
							Social.Entry entry = social.entry(name).orElse(null);

							if (entry == null) {
								context.getSource().sendFeedback(Component.literal("Not in the social list: " + name));
								return 0;
							}

							social.remove(entry.uuid());
							context.getSource().sendFeedback(Component.literal("Removed " + entry.name()));
							return 1;
						})))
				.then(ClientCommandManager.literal("note")
					.then(ClientCommandManager.argument("name", StringArgumentType.word())
						.then(ClientCommandManager.argument("note", StringArgumentType.greedyString())
							.executes(context -> {
								String name = StringArgumentType.getString(context, "name");
								String note = StringArgumentType.getString(context, "note");
								Social.Entry entry = social.entry(name).orElse(null);

								if (entry == null) {
									context.getSource().sendFeedback(Component.literal("Not in the social list: " + name));
									return 0;
								}

								social.setNote(entry.uuid(), note);
								context.getSource().sendFeedback(Component.literal("Note saved for " + entry.name()));
								return 1;
							}))))));
	}

	private SuggestionProvider<FabricClientCommandSource> tabListSuggestions() {
		return (context, builder) -> {
			Minecraft minecraft = Minecraft.getInstance();

			if (minecraft.getConnection() != null) {
				minecraft.getConnection().getOnlinePlayers().forEach(info -> builder.suggest(info.getProfile().name()));
			}

			return builder.buildFuture();
		};
	}

	private int socialAdd(FabricClientCommandSource source, String name, String listArg) {
		Social.RelationList target = null;

		for (Social.RelationList list : social.lists()) {
			if (list.id().equalsIgnoreCase(listArg) || list.name().equalsIgnoreCase(listArg)) {
				target = list;
				break;
			}
		}

		if (target == null) {
			source.sendFeedback(Component.literal("Unknown list: " + listArg));
			return 0;
		}

		String listId = target.id();
		social.addByName(name, listId, entry -> {
			if (entry != null) {
				Social.RelationList list = social.list(entry.listId());
				Minecraft.getInstance().execute(() -> source.sendFeedback(Component.literal("Added " + entry.name() + " to " + (list == null ? listId : list.name()))));
			}
		});
		return 1;
	}

	// ------------------------------------------------------------------
	// CoreServices
	// ------------------------------------------------------------------

	@Override
	public ModuleRegistry modules() {
		return modules;
	}

	@Override
	public ConfigRegistry configs() {
		return configs;
	}

	@Override
	public KeybindManager keybinds() {
		return keybinds;
	}

	@Override
	public Social social() {
		return social;
	}

	@Override
	public ThemeManager themes() {
		return themes;
	}

	@Override
	public Notifier notifier() {
		return notifier;
	}

	@Override
	public Hud hud() {
		return hud;
	}

	@Override
	public Profiles profiles() {
		return profiles;
	}

	@Override
	public Events events() {
		return events;
	}

	@Override
	public CoreLogger logger(String prefix) {
		return CoreLogger.forModule(prefix);
	}

	@Override
	public void openMenu() {
		UiBridge.openMenu();
	}

	@Override
	public void openSettings(String moduleId) {
		UiBridge.openSettings(moduleId);
	}

	@Override
	public void openHudEditor() {
		UiBridge.openHudEditor();
	}

	@Override
	public Module register(Module module) {
		modules.register(module);
		return module;
	}

	@Override
	public List<Module> modulesList() {
		return modules.all();
	}

	// ------------------------------------------------------------------
	// Accessors for the implementation packages
	// ------------------------------------------------------------------

	public ModuleRegistryImpl moduleRegistry() {
		return modules;
	}

	public ConfigRegistryImpl configRegistry() {
		return configs;
	}

	public KeybindManagerImpl keybindManager() {
		return keybinds;
	}

	public SocialImpl socialImpl() {
		return social;
	}

	public ThemeManagerImpl themeManager() {
		return themes;
	}

	public NotifierImpl notifierImpl() {
		return notifier;
	}

	public HudManagerImpl hudManager() {
		return hud;
	}

	public ProfilesImpl profilesImpl() {
		return profiles;
	}

	public KeybindDispatcher keybindDispatcher() {
		return dispatcher;
	}

	/** @return the module id to enabled map, for diagnostics */
	public Map<String, Boolean> enabledMap() {
		return modules.snapshotEnabled();
	}
}
