package com.sighs.apricityui.screen;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.client.Client;
import com.sighs.apricityui.dev.resource.ResourcePreviewDialog;
import com.sighs.apricityui.forge.RenderService;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.dev.perf.PageOpenTiming;
import com.sighs.apricityui.event.Event;
import com.sighs.apricityui.loader.ClientLoader;
import com.sighs.apricityui.render.ScreenDocumentCache;
import com.sighs.apricityui.spi.AuiKeyService;
import com.sighs.apricityui.spi.AuiServices;
import com.sighs.apricityui.render.Base;
import com.sighs.apricityui.render.FrameTimingHud;
import com.sighs.apricityui.render.Mask;
import com.sighs.apricityui.render.PoseMatrices;
import com.sighs.apricityui.style.Cursor;
import com.sighs.apricityui.layout.Size;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.text.StringTextComponent;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nonnull;

import com.sighs.apricityui.viewport.ApricityViewport;

public class ApricityScreen extends Screen implements AuiLinkedScreen {
    private final String templatePath;
    private boolean pauseGame;
    private boolean showDefaultBackground;
    private Document linkedDocument;
    private boolean loggedInitState = false;
    private boolean loggedRenderState = false;

    private PageOpenTiming openTiming;

    public ApricityScreen(String templatePath) {
        super(StringTextComponent.EMPTY);
        this.templatePath = templatePath;
        this.openTiming = PageOpenTiming.start(templatePath, "screen");
    }

    private static boolean isControlModifier(int modifiers) {
        return (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
    }

    public boolean isPauseGame() {
        return pauseGame;
    }

    /**
     * Sets whether Minecraft should pause while this screen is open.
     */
    public ApricityScreen setPauseGame(boolean pauseGame) {
        this.pauseGame = pauseGame;
        return this;
    }

    public boolean isShowDefaultBackground() {
        return showDefaultBackground;
    }

    /**
     * Sets whether Minecraft's standard screen background should be drawn first.
     */
    public ApricityScreen setShowDefaultBackground(boolean showDefaultBackground) {
        this.showDefaultBackground = showDefaultBackground;
        return this;
    }

    public Document getLinkedDocument() {
        return linkedDocument;
    }

    @Override
    protected void init() {
        super.init();

        // Screen.resize() calls init(); recreating the Document here would turn a
        // window resize into a full page reload and wipe form state.
        if (linkedDocument == null || !linkedDocument.isActive()) {
            linkedDocument = Document.create(templatePath, openTiming);
            if (linkedDocument == null && openTiming != null) openTiming.finish("screen-create-failed");
        } else if (openTiming != null) {
            openTiming.finish("screen-reused-document");
        }
        if (linkedDocument != null) {
            linkedDocument.applyViewport(false);
        }
        if (!loggedInitState) {
            loggedInitState = true;
            ApricityViewport viewport = currentViewport();
            ApricityUI.LOGGER.debug(
                    "[AUI Screen] init path={} viewport={}x{} doc={} body={} paintList={}",
                    templatePath,
                    viewport.layoutWidth(),
                    viewport.layoutHeight(),
                    linkedDocument == null ? "<null>" : linkedDocument.getUuid(),
                    linkedDocument == null || linkedDocument.body == null ? "<null>" : linkedDocument.body.tagName,
                    linkedDocument == null ? -1 : linkedDocument.getPaintList().size()
            );
        }
    }

    @Override
    public void resize(@Nonnull Minecraft minecraft, int width, int height) {
        super.resize(minecraft, width, height);
        if (linkedDocument != null) {
            linkedDocument.applyViewport(true);
        }
    }

    @Override
    public void render(@Nonnull MatrixStack poseStack, int mouseX, int mouseY, float partialTick) {
        FrameTimingHud.beginFrame();
        try (var state = RenderService.INSTANCE.pushFilterRenderState()) {
            if (showDefaultBackground) {
                renderBackground(poseStack);
            }
            if (linkedDocument != null) {
                if (!loggedRenderState) {
                    loggedRenderState = true;
                    ApricityUI.LOGGER.debug(
                            "[AUI Screen] render path={} doc={} body={} paintList={} dirty={}",
                            templatePath,
                            linkedDocument.getUuid(),
                            linkedDocument.body == null ? "<null>" : linkedDocument.body.tagName,
                            linkedDocument.getPaintList().size(),
                            linkedDocument.getDirtyElements().size()
                    );
                }
                ApricityViewport viewport = currentViewport();
                poseStack.pushPose();
                try {
                    PoseMatrices.scale2D(poseStack, viewport.renderScale(), viewport.renderScale());
                    Mask.pushScissorScale(viewport.scissorScale(), poseStack);
                    Base.drawScreenDocument(poseStack, linkedDocument,
                            ScreenDocumentCache.attach(linkedDocument));
                } finally {
                    Mask.popScissorScale();
                    poseStack.popPose();
                }
                Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
            }
            ResourcePreviewDialog.draw(poseStack, linkedDocument);
            Base.drawPersistentScreenDocuments(poseStack, linkedDocument);
            Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
            Cursor.drawPseudoCursor(poseStack);
            Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
        } finally {
            FrameTimingHud.endFrame();
            Client.drawFrameTimingHud(poseStack);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (hasControlDown() && handleViewportZoom(delta > 0)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (AuiKeyService.matches(keyCode, AuiServices.keys().reloadKey())) {
            ClientLoader.reload();
            return true;
        }
        if (isControlModifier(modifiers)) {
            if (keyCode == GLFW.GLFW_KEY_EQUAL || keyCode == GLFW.GLFW_KEY_KP_ADD) {
                return handleViewportZoom(true);
            }
            if (keyCode == GLFW.GLFW_KEY_MINUS || keyCode == GLFW.GLFW_KEY_KP_SUBTRACT) {
                return handleViewportZoom(false);
            }
            if (keyCode == GLFW.GLFW_KEY_0 || keyCode == GLFW.GLFW_KEY_KP_0) {
                return resetViewportZoom();
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (linkedDocument != null) {
            if (linkedDocument.body != null) {
                Event.triggerSingle(new Event(linkedDocument.body, "unload", false));
            }
            linkedDocument.remove();
        }
        Size.clearViewportOverride();
        Cursor.resetToDefault();
        super.onClose();
    }

    @Override
    public void removed() {
        if (linkedDocument != null) {
            linkedDocument.remove();
            linkedDocument = null;
        }
        Size.clearViewportOverride();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return pauseGame;
    }

    public boolean handleViewportZoom(boolean zoomIn) {
        return linkedDocument != null && linkedDocument.handleViewportZoom(zoomIn);
    }

    public boolean resetViewportZoom() {
        return linkedDocument != null && linkedDocument.resetViewportZoom();
    }

    private ApricityViewport currentViewport() {
        return linkedDocument == null ? new ApricityViewport(1, 1, 1.0f, 1.0d) : linkedDocument.getViewport();
    }
}
