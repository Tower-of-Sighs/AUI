package com.sighs.apricityui.neoforge;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.render.LegacyBackgroundTarget;
import com.sighs.apricityui.render.RenderBatchStats;
import com.sighs.apricityui.render.FilterRenderer;
import com.sighs.apricityui.spi.AuiRenderService;
import com.sighs.apricityui.spi.FboHandle;
import com.sighs.apricityui.spi.MeshBuilder;
import com.sighs.apricityui.spi.MeshFormat;
import com.sighs.apricityui.spi.MeshMode;
import com.sighs.apricityui.spi.RenderHandle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;

import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Forge implementation of {@link AuiRenderService}, backed by 1.20.1's
 * {@link RenderSystem} global state. On 1.21.5+ this maps to pipeline state.
 */
public final class RenderService implements AuiRenderService {
    public static final RenderService INSTANCE = new RenderService();
    private static final Map<RenderTarget, StencilState> STENCIL_TARGETS = new IdentityHashMap<>();
    private static boolean stencilProbeComplete;
    private final ByteBufferBuilder meshByteBuffer = new ByteBufferBuilder(786432);

    /**
     * Test the same vanilla stencil allocation on a tiny throwaway target first.
     * Some translated GL backends report desktop OpenGL support but reject the
     * depth/stencil framebuffer combination. Probing off-screen avoids letting
     * vanilla destroy the live main target before we know the combination works.
     */
    private static boolean ensureStencilProbe() {
        if (!FilterRenderer.isStencilAvailable()) return false;
        if (stencilProbeComplete) return true;

        RenderTarget probe = null;
        try {
            probe = new TextureTarget(1, 1, true, Minecraft.ON_OSX);
            probe.enableStencil();
            stencilProbeComplete = true;
            return true;
        } catch (RuntimeException failure) {
            disableStencilForSession("framebuffer capability probe failed", failure);
            return false;
        } finally {
            if (probe != null) {
                try {
                    probe.destroyBuffers();
                } catch (RuntimeException cleanupFailure) {
                    ApricityUI.LOGGER.warn(
                            "[ApricityUI] failed to clean up the stencil capability probe",
                            cleanupFailure
                    );
                }
            }
        }
    }

    private static void disableStencilForSession(String reason, RuntimeException failure) {
        STENCIL_TARGETS.clear();
        FilterRenderer.markStencilUnavailable(reason, failure);
    }

    private static void applyStencilToTarget(RenderTarget renderTarget) {
        int framebufferId = renderTarget.frameBufferId;
        int depthTextureId = renderTarget.getDepthTextureId();
        if (framebufferId < 0 || depthTextureId < 0) return;

        StencilState previous = STENCIL_TARGETS.get(renderTarget);
        if (previous != null
                && previous.framebufferId() == framebufferId
                && previous.depthTextureId() == depthTextureId) {
            return;
        }

        int previousFramebuffer = GlStateManager.getBoundFramebuffer();
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebufferId);
            GlStateManager._bindTexture(depthTextureId);
            GlStateManager._texImage2D(
                    GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH32F_STENCIL8,
                    renderTarget.width, renderTarget.height, 0,
                    GL30.GL_DEPTH_STENCIL, GL30.GL_FLOAT_32_UNSIGNED_INT_24_8_REV, null
            );
            GlStateManager._glFramebufferTexture2D(
                    GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT,
                    GL11.GL_TEXTURE_2D, depthTextureId, 0
            );
            renderTarget.checkStatus();
            STENCIL_TARGETS.put(renderTarget, new StencilState(framebufferId, depthTextureId));
        } finally {
            GlStateManager._bindTexture(previousTexture);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFramebuffer);
        }
    }

    /**
     * Keeps the Fabulous chain targets on the same depth format as the
     * stencil-enabled main target. Vanilla copies depth from the main target
     * into these every frame via a raw glBlitFramebuffer with no format check;
     * once the main target switches to GL_DEPTH32F_STENCIL8 the mismatch makes
     * the driver emit GL_INVALID_OPERATION ("Depth formats do not match") every
     * frame and the copy silently fails, so translucent terrain and particles
     * lose occlusion against the opaque world. Called on every stencil-mask
     * begin because these targets are recreated on resource reloads and
     * graphics-mode switches.
     */
    private static void enableFabulousChainStencil() {
        LevelRenderer levelRenderer = Minecraft.getInstance().levelRenderer;
        if (levelRenderer == null) return;
        enableStencilIfPresent(levelRenderer.getTranslucentTarget());
        enableStencilIfPresent(levelRenderer.getItemEntityTarget());
        enableStencilIfPresent(levelRenderer.getParticlesTarget());
        enableStencilIfPresent(levelRenderer.getWeatherTarget());
        enableStencilIfPresent(levelRenderer.getCloudsTarget());
    }

    private static void enableStencilIfPresent(RenderTarget target) {
        if (target == null || !ensureStencilProbe()) return;
        try {
            if (!target.isStencilEnabled()) target.enableStencil();
            applyStencilToTarget(target);
        } catch (RuntimeException failure) {
            disableStencilForSession("Fabulous render target rejected a stencil attachment", failure);
        }
    }

    /**
     * 当前绑定的 framebuffer 是否就是主渲染目标。
     */
    private static boolean isMainFramebuffer(int framebufferId) {
        try {
            RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
            return main != null && main.frameBufferId == framebufferId;
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static void setShaderUniform(String name,
                                         Consumer<Uniform> setter) {
        ShaderInstance shader = RenderSystem.getShader();
        if (shader == null) return;
        Uniform uniform = shader.getUniform(name);
        if (uniform != null) setter.accept(uniform);
    }

    @Override
    public void setModelViewMatrix(Matrix4f matrix) {
        RenderSystem.getModelViewStack().set(matrix);
        RenderSystem.applyModelViewMatrix();
    }

    @Override
    public Matrix4f getModelViewMatrix() {
        return RenderSystem.getModelViewMatrix();
    }

    @Override
    public Matrix4f getProjectionMatrix() {
        return RenderSystem.getProjectionMatrix();
    }

    @Override
    public void setProjectionMatrix(Matrix4f matrix) {
        RenderSystem.setProjectionMatrix(matrix, RenderSystem.getVertexSorting());
    }

    @Override
    public void enableDepthTest() {
        RenderSystem.enableDepthTest();
    }

    @Override
    public void disableDepthTest() {
        RenderSystem.disableDepthTest();
    }

    @Override
    public void enableBlend() {
        RenderSystem.enableBlend();
    }

    @Override
    public void setBlendFunc(int srcFactor, int dstFactor) {
        RenderSystem.blendFunc(srcFactor, dstFactor);
    }

    @Override
    public MeshBuilder beginMesh(MeshMode mode, MeshFormat format) {
        VertexFormat.Mode m = mode == MeshMode.QUADS ? VertexFormat.Mode.QUADS : VertexFormat.Mode.TRIANGLES;
        VertexFormat fmt = format == MeshFormat.POSITION ? DefaultVertexFormat.POSITION
                : format == MeshFormat.POSITION_TEX ? DefaultVertexFormat.POSITION_TEX
                  : DefaultVertexFormat.POSITION_COLOR;
        // BufferBuilder is a lightweight view over this reusable native byte
        // buffer. The finished MeshData is closed by BufferUploader, while the
        // backing allocation remains available for the next AUI batch.
        BufferBuilder buf = new BufferBuilder(meshByteBuffer, m, fmt);
        return MeshBuilder.of(buf);
    }

    @Override
    public void emitVertex(Object mesh, Matrix4f mat, float x, float y, float z, int r, int g, int b, int a) {
        ((BufferBuilder) mesh).addVertex(mat, x, y, z).setColor(r, g, b, a);
    }

    @Override
    public void submitMesh(Object mesh) {
        // 1.21's build() returns null for an empty buffer (buildOrThrow() throws
        // "BufferBuilder was empty"); a batch with no vertices is a legit no-op.
        MeshData meshData = ((BufferBuilder) mesh).build();
        if (meshData != null) {
            BufferUploader.drawWithShader(meshData);
        }
    }

    /**
     * Bundles the {@link MultiBufferSource.BufferSource} with the render type it batches.
     */
    private record TextureBatchHandle(MultiBufferSource.BufferSource source, RenderType renderType) {
    }

    @Override
    public Object beginTextureBatch(RenderHandle render) {
        RenderType renderType = render.as();
        return new TextureBatchHandle(Minecraft.getInstance().renderBuffers().bufferSource(), renderType);
    }

    @Override
    public void emitTextureQuad(Object batch, Matrix4f mat, float x, float y, float width, float height,
                                float u0, float v0, float u1, float v1) {
        emitTextureQuad(batch, mat, x, y, width, height, u0, v0, u1, v1, 0xFFFFFFFF);
    }

    @Override
    public void emitTextureQuad(Object batch, Matrix4f mat, float x, float y, float width, float height,
                                float u0, float v0, float u1, float v1, int colorArgb) {
        TextureBatchHandle handle = (TextureBatchHandle) batch;
        VertexConsumer consumer = handle.source().getBuffer(handle.renderType());
        int a = (colorArgb >>> 24) & 0xFF;
        int r = (colorArgb >>> 16) & 0xFF;
        int g = (colorArgb >>> 8) & 0xFF;
        int b = colorArgb & 0xFF;
        consumer.addVertex(mat, x, y + height, 0.0F).setColor(r, g, b, a).setUv(u0, v1).setLight(0xF000F0);
        consumer.addVertex(mat, x + width, y + height, 0.0F).setColor(r, g, b, a).setUv(u1, v1).setLight(0xF000F0);
        consumer.addVertex(mat, x + width, y, 0.0F).setColor(r, g, b, a).setUv(u1, v0).setLight(0xF000F0);
        consumer.addVertex(mat, x, y, 0.0F).setColor(r, g, b, a).setUv(u0, v0).setLight(0xF000F0);
    }

    @Override
    public void flushTextureBatch(Object batch, RenderHandle render) {
        TextureBatchHandle handle = (TextureBatchHandle) batch;
        handle.source().endBatch(handle.renderType());
    }

    @Override
    public void emitVertexUV(Object mesh, Matrix4f mat, float x, float y, float z, float u, float v) {
        ((BufferBuilder) mesh).addVertex(mat, x, y, z).setUv(u, v);
    }

    @Override
    public FboHandle createOffscreenTarget(int width, int height, boolean useDepth) {
        TextureTarget target = new TextureTarget(width, height, useDepth, Minecraft.ON_OSX);
        return FboHandle.of(target, width, height);
    }

    @Override
    public FboHandle getMainRenderTarget() {
        RenderTarget target = Minecraft.getInstance().getMainRenderTarget();
        return FboHandle.of(target, target.width, target.height);
    }

    @Override
    public void enableStencil(FboHandle target) {
        if (target == null) return;
        RenderTarget renderTarget = target.as();
        if (!renderTarget.useDepth) return;
        if (!ensureStencilProbe()) return;

        // 先记录需要 stencil 的目标（含 main target 的 Fabulous 链），再统一
        // 手动挂 GL_DEPTH32F_STENCIL8。vanilla 的 enableStencil() 只在各 target
        // 自己内部格式间切换，main 与 chain 之间仍可能不匹配，导致每帧
        // glBlitFramebuffer 报 "Depth formats do not match"。
        if (renderTarget == Minecraft.getInstance().getMainRenderTarget()) {
            enableFabulousChainStencil();
        }
        try {
            applyStencilToTarget(renderTarget);
        } catch (RuntimeException failure) {
            disableStencilForSession("render target rejected a stencil attachment", failure);
        }
    }

    @Override
    public void alignDepthFormatForCopy(FboHandle source, FboHandle destination) {
        RenderTarget from = source == null ? null : source.as();
        RenderTarget to = destination == null ? null : destination.as();
        if (from == null || to == null || !to.useDepth) return;
        // Vanilla's stencil path always allocates GL_DEPTH32F_STENCIL8, so a
        // stencil-enabled source and destination are guaranteed to match.
        if (from.isStencilEnabled() && !to.isStencilEnabled() && ensureStencilProbe()) {
            try {
                to.enableStencil();
            } catch (RuntimeException failure) {
                disableStencilForSession("depth-copy target rejected a stencil attachment", failure);
            }
        }
    }

    /**
     * Re-applies stencil to the Fabulous chain targets after they are recreated
     * by resource reloads or graphics-mode switches while the main target keeps
     * its stencil-enabled depth format. Called once per client tick; cheap
     * (null/boolean checks) unless a target actually needs rebuilding.
     */
    public void reconcileFabulousChainStencil() {
        Minecraft minecraft = Minecraft.getInstance();
        // 初始资源重载期间客户端 tick 已经在跑，但别的模组的 RenderTarget mixin
        // 会在 createBuffers 里读还没装载的 ModConfigSpec，直接抛异常并杀掉游戏。
        // 等加载界面消失后再重建，仍早于该帧的 GUI 绘制。
        if (minecraft == null || minecraft.getOverlay() != null) return;
        RenderTarget main = minecraft.getMainRenderTarget();
        if (main == null) return;
        if (!ensureStencilProbe()) return;
        // RenderTarget.enableStencil() 会重建该目标。必须在客户端 tick（渲染帧之前）
        // 完成，不能等到 GUI 绘制期第一处 clip-path/圆角遮罩再懒安装——那会清掉
        // 已经画好的帧，表现为全屏黑闪一下。
        try {
            if (!main.isStencilEnabled()) main.enableStencil();
        } catch (RuntimeException failure) {
            disableStencilForSession("main render target rejected a stencil attachment", failure);
            return;
        }
        if (main.isStencilEnabled()) enableFabulousChainStencil();
    }

    @Override
    public void destroyBuffers(FboHandle target) {
        RenderTarget renderTarget = target.as();
        STENCIL_TARGETS.remove(renderTarget);
        renderTarget.destroyBuffers();
    }

    @Override
    public void clear(FboHandle target, float r, float g, float b, float a) {
        RenderTarget rt = target.as();
        rt.setClearColor(r, g, b, a);
        rt.clear(Minecraft.ON_OSX);
    }

    @Override
    public void bindWrite(FboHandle target, boolean setViewport) {
        target.<RenderTarget>as().bindWrite(setViewport);
    }

    @Override
    public void bindColorTexture(FboHandle target, int unit) {
        RenderSystem.setShaderTexture(unit, target.<RenderTarget>as().getColorTextureId());
    }

    @Override
    public void drawOffscreenTexture(Matrix4f matrix, FboHandle target, float width, float height) {
        RenderStateScope state = pushFilterRenderState();
        try {
            bindColorTexture(target, 0);
            setShader(GameRenderer.getPositionTexShader());
            enableBlend();
            setBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            MeshBuilder mesh = beginMesh(MeshMode.QUADS, MeshFormat.POSITION_TEX);
            mesh.vertexUV(matrix, 0, height, 0, 0, 1);
            mesh.vertexUV(matrix, width, height, 0, 1, 1);
            mesh.vertexUV(matrix, width, 0, 0, 1, 0);
            mesh.vertexUV(matrix, 0, 0, 0, 0, 0);
            mesh.submit();
        } finally {
            if (state != null) state.close();
        }
    }

    @Override
    public RenderStateScope pushFilterRenderState() {
        return LegacyFilterState.capture();
    }

    @Override
    public void blitFramebuffer(FboHandle source, FboHandle target, int srcX0, int srcY0, int srcX1, int srcY1) {
        RenderTarget src = source.as();
        RenderTarget dst = target.as();
        int previousReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, src.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, dst.frameBufferId);
            GlStateManager._glBlitFrameBuffer(
                    srcX0, srcY0, srcX1, srcY1,
                    0, 0, dst.width, dst.height,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR
            );
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousReadFbo);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDrawFbo);
        }
    }

    @Override
    public Object createDynamicTexture(String name, Object nativeImage, boolean linear) {
        DynamicTexture texture = new DynamicTexture((NativeImage) nativeImage);
        texture.setFilter(linear, false);
        return texture;
    }

    @Override
    public void uploadTextureRegion(Object texture, Object nativeImage, int x, int y, int width, int height, boolean linear) {
        ((DynamicTexture) texture).bind();
        ((NativeImage) nativeImage).upload(0, x, y, x, y, width, height, linear, false);
    }

    @Override
    public boolean uploadTexturePixels(Object texture, ByteBuffer pixels, int byteOffset,
                                       int x, int y, int width, int height) {
        ((DynamicTexture) texture).bind();
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        pixels.position(byteOffset);
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, x, y, width, height,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        return true;
    }

    @Override
    public Object createDynamicTexture(String name, int width, int height, boolean linear) {
        DynamicTexture texture = new DynamicTexture(width, height, true);
        texture.setFilter(linear, false);
        return texture;
    }

    @Override
    public void drawScreenTexture(Object graphics, Object texture, Object location,
                                  int x, int y, int width, int height, float alpha) {
        GuiGraphics guiGraphics = (GuiGraphics) graphics;
        guiGraphics.setColor(1.0f, 1.0f, 1.0f, alpha);
        guiGraphics.blit((ResourceLocation) location, x, y, width, height,
                0.0f, 0.0f, width, height, width, height);
        guiGraphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    @Override
    public Object getBackgroundShader() {
        return ShaderRegistry.getBackgroundShader();
    }

    @Override
    public void destroyBackgroundTarget(FboHandle target) {
        LegacyBackgroundTarget.destroy(this, target);
    }

    @Override
    public RenderStateScope pushBackgroundTarget(FboHandle target) {
        return LegacyBackgroundTarget.open(this, target);
    }

    @Override
    public void setImagePixel(Object nativeImage, int x, int y, int pixel) {
        ((NativeImage) nativeImage).setPixelRGBA(x, y, pixel);
    }

    @Override
    public void writeImagePixels(Object nativeImage, int x, int y, int width, int height, int[] abgrPixels) {
        NativeImage image = (NativeImage) nativeImage;
        int index = 0;
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                image.setPixelRGBA(x + col, y + row, abgrPixels[index++]);
            }
        }
    }

    @Override
    public void closeTexture(Object texture) {
        ((DynamicTexture) texture).close();
    }

    @Override
    public void registerTexture(Object texture, Object location) {
        Minecraft.getInstance().getTextureManager().register((ResourceLocation) location, (AbstractTexture) texture);
    }

    @Override
    public void releaseTexture(Object location) {
        Minecraft.getInstance().getTextureManager().release((ResourceLocation) location);
    }

    @Override
    public void setShader(Object shader) {
        RenderSystem.setShader(() -> (ShaderInstance) shader);
    }

    @Override
    public void setPositionColorShader() {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
    }

    @Override
    public void setShaderColor(float a, float r, float g, float b) {
        RenderSystem.setShaderColor(a, r, g, b);
    }

    @Override
    public Object getFilterShader() {
        return ShaderRegistry.getFilterShader();
    }

    @Override
    public Object getFilterBlurShader() {
        return ShaderRegistry.getFilterBlurShader();
    }

    @Override
    public Object getFilterBlendShader() {
        return ShaderRegistry.getFilterBlendShader();
    }

    @Override
    public Object getFilterMaskShader(boolean luminance) {
        // luminance 由 filter_mask.fsh 的 MaskLuminance uniform 驱动，同一 shader
        return ShaderRegistry.getFilterMaskShader();
    }

    @Override
    public Object getFilterMaskMergeShader(MaskCompositeOp op) {
        return switch (op) {
            case INTERSECT -> ShaderRegistry.getFilterMaskIntersectShader();
            case SUBTRACT -> ShaderRegistry.getFilterMaskSubtractShader();
            case EXCLUDE -> ShaderRegistry.getFilterMaskExcludeShader();
        };
    }

    @Override
    public void setDepthFunc(int func) {
        RenderSystem.depthFunc(func);
    }

    @Override
    public void setDepthMask(boolean write) {
        GlStateManager._depthMask(write);
    }

    @Override
    public boolean isDepthTestEnabled() {
        return GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
    }

    @Override
    public boolean isDepthMaskEnabled() {
        return GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
    }

    @Override
    public void setBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
    }

    @Override
    public void disableBlend() {
        RenderSystem.disableBlend();
    }

    @Override
    public void enableCull() {
        RenderSystem.enableCull();
    }

    @Override
    public void disableCull() {
        RenderSystem.disableCull();
    }

    @Override
    public boolean isCullEnabled() {
        return GL11.glIsEnabled(GL11.GL_CULL_FACE);
    }

    @Override
    public void enablePolygonOffset() {
        RenderSystem.enablePolygonOffset();
    }

    @Override
    public void disablePolygonOffset() {
        RenderSystem.disablePolygonOffset();
    }

    @Override
    public void polygonOffset(float factor, float units) {
        RenderSystem.polygonOffset(factor, units);
    }

    @Override
    public void enableScissorTest() {
        GlStateManager._enableScissorTest();
    }

    @Override
    public void scissorBox(int x, int y, int width, int height) {
        GlStateManager._scissorBox(x, y, width, height);
    }

    @Override
    public void disableScissorTest() {
        GlStateManager._disableScissorTest();
    }

    @Override
    public void enableStencilTest() {
        GL11.glEnable(GL11.GL_STENCIL_TEST);
    }

    @Override
    public void disableStencilTest() {
        GL11.glDisable(GL11.GL_STENCIL_TEST);
    }

    @Override
    public void setStencilMask(int mask) {
        GL11.glStencilMask(mask);
    }

    @Override
    public void setStencilFunc(int func, int ref, int mask) {
        GL11.glStencilFunc(func, ref, mask);
    }

    @Override
    public void setStencilOp(int sfail, int dpfail, int dppass) {
        GL11.glStencilOp(sfail, dpfail, dppass);
    }

    @Override
    public void clearStencilBuffer() {
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
    }

    @Override
    public void clearDepthBuffer() {
        boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        double clearDepth = GL11.glGetDouble(GL11.GL_DEPTH_CLEAR_VALUE);
        try {
            GlStateManager._depthMask(true);
            GlStateManager._disableScissorTest();
            GL11.glClearDepth(1.0D);
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        } finally {
            GL11.glClearDepth(clearDepth);
            GlStateManager._depthMask(depthWrite);
            if (scissor) GlStateManager._enableScissorTest();
        }
    }

    @Override
    public void setColorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        GL11.glColorMask(red, green, blue, alpha);
    }

    @Override
    public boolean isOnRenderThread() {
        return RenderSystem.isOnRenderThread();
    }

    @Override
    public void recordRenderCall(Runnable task) {
        RenderSystem.recordRenderCall(task::run);
    }

    @Override
    public String getGLVersionString() {
        return GL11.glGetString(GL11.GL_VERSION);
    }

    @Override
    public boolean supportsStencil() {
        return true;
    }

    @Override
    public boolean currentTargetHasStencil() {
        int framebufferId = GlStateManager.getBoundFramebuffer();
        for (StencilState state : STENCIL_TARGETS.values()) {
            if (state.framebufferId() == framebufferId) return true;
        }
        // 主渲染目标不在登记表里是正常状态：登记表只记录 AUI 显式挂过 stencil 的
        // 离屏 / Fabulous 链目标。这里若直接返回 false，stencilUsable() 会永远为假，
        // 而 enableStencil() 只在 stencil 分支被选中时才会调用 -> 登记永远不会发生，
        // 形成自锁：clip-path 一律退化成矩形 scissor（三角形被裁成正方形）。
        // 主渲染目标的能力由平台 supportsStencil() 代表，此处只需区分不同的
        // 输出目标（如 26.1 的 PIP depth-only 附件）。
        return isMainFramebuffer(framebufferId);
    }

    @Override
    public void flushSharedBuffers() {
        Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
        // 计入帧统计：逐物品绘制会成倍放大这里的调用次数（issue #95 的观测指标）
        RenderBatchStats.recordSharedFlush();
    }

    @Override
    public void setShaderUniformFloat(String name, float value) {
        setShaderUniform(name, uniform -> uniform.set(value));
    }

    @Override
    public void setShaderUniform2f(String name, float a, float b) {
        setShaderUniform(name, uniform -> uniform.set(a, b));
    }

    @Override
    public void setShaderUniform3f(String name, float a, float b, float c) {
        setShaderUniform(name, uniform -> uniform.set(a, b, c));
    }

    @Override
    public void setShaderUniform4f(String name, float a, float b, float c, float d) {
        setShaderUniform(name, uniform -> uniform.set(a, b, c, d));
    }

    @Override
    public void setShaderUniformI(String name, int value) {
        setShaderUniform(name, uniform -> uniform.set(value));
    }

    private record StencilState(int framebufferId, int depthTextureId) {
    }

    private static final class LegacyFilterState implements RenderStateScope {
        private static final int SHADER_SAMPLER_COUNT = 12;

        private final ShaderInstance shader;
        private final int program;
        private final int[] shaderTextures;
        private final int[] boundTextures;
        private final int activeTexture;
        private final float[] shaderColor;
        private final boolean blend;
        private final int srcRgb;
        private final int dstRgb;
        private final int srcAlpha;
        private final int dstAlpha;
        private final boolean depthTest;
        private final int depthFunc;
        private final boolean depthMask;
        private final boolean cull;
        private boolean closed;

        private LegacyFilterState(ShaderInstance shader, int program, int[] shaderTextures,
                                  int[] boundTextures, int activeTexture, float[] shaderColor,
                                  boolean blend, int srcRgb, int dstRgb, int srcAlpha, int dstAlpha,
                                  boolean depthTest, int depthFunc, boolean depthMask, boolean cull) {
            this.shader = shader;
            this.program = program;
            this.shaderTextures = shaderTextures;
            this.boundTextures = boundTextures;
            this.activeTexture = activeTexture;
            this.shaderColor = shaderColor;
            this.blend = blend;
            this.srcRgb = srcRgb;
            this.dstRgb = dstRgb;
            this.srcAlpha = srcAlpha;
            this.dstAlpha = dstAlpha;
            this.depthTest = depthTest;
            this.depthFunc = depthFunc;
            this.depthMask = depthMask;
            this.cull = cull;
        }

        private static LegacyFilterState capture() {
            int activeTexture = GlStateManager._getActiveTexture();
            int[] shaderTextures = new int[SHADER_SAMPLER_COUNT];
            int[] boundTextures = new int[SHADER_SAMPLER_COUNT];
            for (int unit = 0; unit < SHADER_SAMPLER_COUNT; unit++) {
                shaderTextures[unit] = RenderSystem.getShaderTexture(unit);
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                boundTextures[unit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            }
            GlStateManager._activeTexture(activeTexture);

            return new LegacyFilterState(
                    RenderSystem.getShader(),
                    GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                    shaderTextures,
                    boundTextures,
                    activeTexture,
                    RenderSystem.getShaderColor().clone(),
                    GL11.glIsEnabled(GL11.GL_BLEND),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                    GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                    GL11.glGetInteger(GL11.GL_DEPTH_FUNC),
                    GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                    GL11.glIsEnabled(GL11.GL_CULL_FACE)
            );
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;

            // Keep ShaderInstance's BlendMode cache synchronized with the GL
            // state restored below. Vanilla's vignette configures blending
            // manually before drawing with an otherwise opaque shader.
            RenderSystem.setShader(() -> shader);
            if (shader != null) {
                shader.apply();
                shader.clear();
            }

            for (int unit = 0; unit < SHADER_SAMPLER_COUNT; unit++) {
                RenderSystem.setShaderTexture(unit, shaderTextures[unit]);
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                GlStateManager._bindTexture(boundTextures[unit]);
            }
            GlStateManager._activeTexture(activeTexture);

            GlStateManager._glUseProgram(program);
            RenderSystem.setShaderColor(shaderColor[0], shaderColor[1], shaderColor[2], shaderColor[3]);
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (blend) RenderSystem.enableBlend();
            else RenderSystem.disableBlend();
            RenderSystem.depthFunc(depthFunc);
            GlStateManager._depthMask(depthMask);
            if (depthTest) RenderSystem.enableDepthTest();
            else RenderSystem.disableDepthTest();
            if (cull) RenderSystem.enableCull();
            else RenderSystem.disableCull();
        }
    }
}
