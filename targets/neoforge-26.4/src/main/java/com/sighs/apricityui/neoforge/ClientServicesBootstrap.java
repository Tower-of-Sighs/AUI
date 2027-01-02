package com.sighs.apricityui.neoforge;

import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.client.gui.ApricityGuiLayers;
import com.sighs.apricityui.media.openal.OpenAlAudioService;
import com.sighs.apricityui.model.ModelRenderService;
import com.sighs.apricityui.registry.ApricityUIRegistry;
import com.sighs.apricityui.registry.ClientMenuScreens;
import com.sighs.apricityui.spi.AuiServices;
import com.sighs.apricityui.startup.StartupHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.event.RegisterPictureInPictureRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;

import static com.sighs.apricityui.spi.DeveloperTools.TOOLS;

/**
 * Client-only service and 26.4 render-event wiring.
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
        StartupHooks.dispatch();
        TOOLS.installLogBridge(ApricityUI.LOGGER);
        ApricityUIRegistry.register();

        // Keep the main render target at vanilla's D32_FLOAT depth format: in 26.4
        // LevelRenderer opens its main pass with RenderPassLayouts.COLOR_DEPTH
        // (D32_FLOAT), so enabling stencil on MainTarget via
        // ConfigureMainRenderTargetEvent crashes on attachment format mismatch.
        // AUI's PIP and offscreen filter targets allocate their own
        // D32_FLOAT_S8_UINT attachments for rounded/clip-path stencil masks.
        modEventBus.addListener(ClientServicesBootstrap::registerRenderPipelines);
        modEventBus.addListener(ClientServicesBootstrap::registerGuiLayers);
        ClientMenuScreens.register(modEventBus);
        modEventBus.addListener(ClientServicesBootstrap::registerPipRenderers);
    }

    private static void registerRenderPipelines(RegisterRenderPipelinesEvent event) {
        PipelineRegistry.registerPipelines(event);
    }

    private static void registerGuiLayers(RegisterHudLayersEvent event) {
        ApricityGuiLayers.register(event);
    }

    private static void registerPipRenderers(RegisterPictureInPictureRenderersEvent event) {
        ApricityGuiLayers.registerPictureInPictureRenderers(event);
    }
}
