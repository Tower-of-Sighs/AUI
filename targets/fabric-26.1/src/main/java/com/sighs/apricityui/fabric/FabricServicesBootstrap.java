package com.sighs.apricityui.fabric;

import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.dev.DevToolsLogBridge;
import com.sighs.apricityui.media.openal.OpenAlAudioService;
import com.sighs.apricityui.model.ModelRenderService;
import com.sighs.apricityui.spi.AuiServices;
import com.sighs.apricityui.startup.StartupHooks;
import com.sighs.apricityui.webview.NativeWebViewService;
import com.sighs.apricityui.webview.StartupLoadingOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;

public final class FabricServicesBootstrap {
    public static void initCommon() {
        AuiServices.setNetwork(FabricNetworkService.INSTANCE);
        AuiServices.setExpander(new FabricDocumentExpander());
        AuiServices.setConfig(FabricConfigService.INSTANCE);
        AuiServices.setScript(FabricScriptService.INSTANCE);
    }

    public static void initClient() {
        AuiServices.setClient(FabricClientService.INSTANCE);
        AuiServices.setResources(ResourceService.INSTANCE);
        AuiServices.setKeys(FabricKeyService.INSTANCE);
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
        DevToolsLogBridge.install(ApricityUI.LOGGER);
    }
}
