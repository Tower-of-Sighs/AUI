package com.sighs.apricityui.forge;

import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.dev.DevToolsLogBridge;
import com.sighs.apricityui.media.openal.OpenAlAudioService;
import com.sighs.apricityui.model.ModelRenderService;
import com.sighs.apricityui.registry.ApricityUIRegistry;
import com.sighs.apricityui.spi.AuiServices;
import com.sighs.apricityui.startup.StartupHooks;
import com.sighs.apricityui.webview.NativeWebViewService;
import com.sighs.apricityui.webview.StartupLoadingOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.io.IOException;

/**
 * Client-only service and shader wiring.
 */
public final class ClientServicesBootstrap {
    public static void init(IEventBus modEventBus) {
        AuiServices.setClient(ClientService.INSTANCE);
        AuiServices.setResources(ResourceService.INSTANCE);
        AuiServices.setKeys(KeyService.INSTANCE);
        AuiServices.setRender(RenderService.INSTANCE);
        AuiServices.setItems(ItemRenderService.INSTANCE);
        AuiServices.setModels(ModelRenderService.INSTANCE);
        AuiServices.setAudio(OpenAlAudioService.create(
                () -> Minecraft.getInstance().options
                        .getSoundSourceVolume(SoundSource.MASTER)));
        AuiServices.setWebView(NativeWebViewService.INSTANCE);
        // Start the loading screen's browser now: by the time the loading overlay appears the
        // page is already there, instead of the browser starting while resources load.
        // Startup hooks run first: the page they configure is the page the browser opens.
        StartupHooks.dispatch();
        StartupLoadingOverlay.prepare();
        modEventBus.addListener((RegisterClientReloadListenersEvent event) ->
                event.registerReloadListener((ResourceManagerReloadListener)
                        resources -> ModelRenderService.invalidate()));
        DevToolsLogBridge.install(ApricityUI.LOGGER);
        ApricityUIRegistry.register();
        modEventBus.addListener(ClientServicesBootstrap::onRegisterShaders);
    }

    private static void onRegisterShaders(RegisterShadersEvent event) {
        try {
            ShaderRegistry.register(event);
        } catch (IOException ignored) {
        }
    }
}
