package dev.core.impl;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import dev.core.api.CoreLib;

/** The client entrypoint of Core Lib. */
public final class CoreLibClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		CoreLibImpl impl = new CoreLibImpl();
		CoreLib.install(impl);
		impl.init();
		ClientTickEvents.END_CLIENT_TICK.register(client -> impl.tick());
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> impl.registerCommands(dispatcher));
	}
}
