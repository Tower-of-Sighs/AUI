package com.sighs.apricityui.neoforge;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.RenderSystem.AutoStorageIndexBuffer;
import com.mojang.renderpearl.util.ScissorState;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.sighs.apricityui.render.BackgroundUniforms;
import com.sighs.apricityui.render.OutputTargets;
import com.sighs.apricityui.render.PipelineCache;
import com.sighs.apricityui.render.RenderBatchStats;
import com.sighs.apricityui.render.RenderCompatibility;
import com.sighs.apricityui.render.SampledDynamicTexture;
import com.sighs.apricityui.spi.AuiRenderService;
import com.sighs.apricityui.spi.FboHandle;
import com.sighs.apricityui.spi.MeshBuilder;
import com.sighs.apricityui.spi.MeshFormat;
import com.sighs.apricityui.spi.MeshMode;
import com.sighs.apricityui.spi.RenderHandle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * NeoForge 26.3 render bridge.
 *
 * <p>26.3 keeps the immutable {@link RenderPipeline} model of 26.1 but deleted the
 * global output redirect ({@code RenderSystem.outputColorTextureOverride}) and the
 * shared {@code MultiBufferSource}: the {@link RenderPass} a draw is recorded into
 * <em>is</em> the destination. This service therefore records the state intent that
 * common code expresses through the SPI, materialises it at {@link #submitMesh} time
 * via {@link PipelineCache}, and draws every mesh with an explicit pass over
 * {@link OutputTargets#currentTarget()}.</p>
 *
 * <p>Batched textured quads ({@link #beginTextureBatch} / {@link #flushTextureBatch})
 * are queued into a local {@link BufferBuilder} and drawn in one pass at flush time,
 * built from {@code RenderType.prepare()} (pipeline + {@code DynamicTransforms} +
 * sampler bindings), which is the 26.3 shape of the old
 * {@code MultiBufferSource}/{@code endBatch} pair.</p>
 *
 * <p>CPU projections always use classic [-1,1] depth. GUI draws use classic
 * depth order; {@link #pushWorldProjection} selects reverse depth for world
 * draws. {@link #setProjectionMatrix} maps to the device clip range and tracks
 * temporary GUI/filter orthographic projections inside a world scope.</p>
 */
public final class RenderService implements AuiRenderService {
    public static final RenderService INSTANCE = new RenderService();

    private final Matrix4f projection = new Matrix4f();
    private final Map<Identifier, Object> registeredTextures = new HashMap<>();
    private boolean scissorEnabled;
    private int scissorX;
    private int scissorY;
    private int scissorWidth;
    private int scissorHeight;
    private final GpuTextureView[] samplers = new GpuTextureView[8];
    /** Vertex arena shared by every immediate mesh built through {@link #beginMesh}. */
    private final ByteBufferBuilder meshByteBuffer = new ByteBufferBuilder(786432);
    /**
     * Separate arena for {@link #beginTextureBatch}: a texture batch may stay open
     * across a mesh submission, and both builders would otherwise interleave their
     * reservations in one arena.
     */
    private final ByteBufferBuilder imageByteBuffer = new ByteBufferBuilder(786432);
    private ProjectionMatrixBuffer projectionBuffer;
    private boolean depthTest;
    private int depthFunc = GL11.GL_LEQUAL;
    private boolean depthMask = true;
    private boolean blend;
    private int srcRgb = GL11.GL_SRC_ALPHA;
    private int dstRgb = GL11.GL_ONE_MINUS_SRC_ALPHA;
    private int srcAlpha = GL11.GL_ONE;
    private int dstAlpha = GL11.GL_ONE_MINUS_SRC_ALPHA;
    private boolean cull;
    private boolean polygonOffset;
    private float biasScale;
    private float biasUnits;
    private int colorWriteMask = 0xF;
    private boolean stencilTest;
    private int stencilWriteMask = 0xFF;
    private int stencilFunc = GL11.GL_ALWAYS;
    private int stencilRef;
    private int stencilReadMask = 0xFF;
    private int stencilSfail = GL11.GL_KEEP;
    private int stencilDpfail = GL11.GL_KEEP;
    private int stencilDppass = GL11.GL_KEEP;
    private RenderPipeline currentShader;
    /** Upload arena for the mesh a pass is about to draw (filter, image and plain meshes). */
    private GpuBuffer meshVertexBuffer;
    private long meshVertexCapacity;
    private GpuBuffer filterUniformBuffer;
    // Custom filter values travel in the std140 block below instead of the old
    // per-uniform ShaderInstance setters. These fields mirror the FilterParams
    // block (10 vec4s) consumed by the filter/filter_blur fragment shaders.
    private float brightness = 1.0f;
    private float contrast = 1.0f;
    private float saturate = 1.0f;
    private float sepia;
    private float grayscale;
    private float invert;
    private float hueRotate;
    private float opacity = 1.0f;
    private float forceAlpha;
    private float clipEnabled;
    private float dynamicRangeLimit = 1.0f;
    private float radius;
    private float shadowOffsetX;
    private float shadowOffsetY;
    private float uvPerGuiX = 1.0f;
    private float uvPerGuiY = 1.0f;
    private float guiWidth;
    private float guiHeight;
    private float inputWidth;
    private float inputHeight;
    private float shadowColorR;
    private float shadowColorG;
    private float shadowColorB;
    private float shadowColorA;
    private float clipX;
    private float clipY;
    private float clipWidth;
    private float clipHeight;
    private float clipRadiusTopLeft;
    private float clipRadiusTopRight;
    private float clipRadiusBottomRight;
    private float clipRadiusBottomLeft;
    private float clipRadiusTopLeftY;
    private float clipRadiusTopRightY;
    private float clipRadiusBottomRightY;
    private float clipRadiusBottomLeftY;
    private float directionX;
    private float directionY;
    private float blendMode;

    @Override
    public Matrix4f getModelViewMatrix() {
        return RenderSystem.getModelViewMatrixCopy();
    }

    @Override
    public Matrix4f getProjectionMatrix() {
        return new Matrix4f(projection);
    }

    private Matrix4f worldProjection;
    private boolean reverseDepth;

    /** All incoming matrices are CPU classic [-1,1], never GPU-remapped matrices. */
    @Override
    public void setProjectionMatrix(Matrix4f matrix) {
        projection.set(matrix);
        // A filter temporarily installs an affine GUI ortho within a world scope.
        // Restoring the world matrix (including an orthographic world camera) returns
        // to reverse depth; other perspective matrices in that scope are world too.
        boolean perspective = matrix.m03() != 0 || matrix.m13() != 0
                || matrix.m23() != 0 || matrix.m33() != 1;
        reverseDepth = worldProjection != null && (perspective || matrix.equals(worldProjection));
        if (projectionBuffer == null) projectionBuffer = new ProjectionMatrixBuffer("apricityui");
        RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(
                        RenderCompatibility.projection(matrix,
                                RenderSystem.getDevice().getDeviceInfo().isZZeroToOne(), reverseDepth)),
                perspective ? ProjectionType.PERSPECTIVE : ProjectionType.ORTHOGRAPHIC);
    }

    /**
     * Installs a classic CPU world projection, converted to reverse depth for GPU draws.
     * The caller owns model-view and target selection. Close restores the actual GPU
     * projection/type, CPU matrix, logical target and domain; scopes are LIFO/idempotent.
     */
    public RenderStateScope pushWorldProjection(Matrix4f cpuClassicProjection) {
        Matrix4f previousProjection = new Matrix4f(projection);
        Matrix4f previousWorld = worldProjection;
        boolean previousReverse = reverseDepth;
        GpuBufferSlice previousGpu = RenderSystem.getProjectionMatrixBuffer();
        ProjectionType previousType = RenderSystem.getProjectionType();
        RenderTarget previousTarget = OutputTargets.explicitTarget();
        ProjectionMatrixBuffer previousBuffer = projectionBuffer;
        // Isolate the world upload buffer: otherwise writing the new projection would
        // mutate the old slice that close must restore (nested world scopes included).
        projectionBuffer = null;
        worldProjection = new Matrix4f(cpuClassicProjection);
        setProjectionMatrix(cpuClassicProjection);
        return new RenderStateScope() {
            private boolean closed;
            @Override
            public void close() {
                if (closed) return;
                closed = true;
                ProjectionMatrixBuffer worldBuffer = projectionBuffer;
                projectionBuffer = previousBuffer;
                projection.set(previousProjection);
                worldProjection = previousWorld;
                reverseDepth = previousReverse;
                OutputTargets.setCurrent(previousTarget);
                RenderSystem.setProjectionMatrix(previousGpu, previousType);
                if (worldBuffer != null) worldBuffer.close();
            }
        };
    }

    /**
     * Adapts an original (not already adapted) material to the current draw domain.
     * vanillaReverseDepth describes the source material's depth/bias convention;
     * AUI immediate/image pipelines pass false, vanilla item/world materials true.
     * Current AUI stencil replaces source stencil; absent attachments disable it.
     */
    public RenderPipeline adaptPipeline(RenderPipeline source, boolean vanillaReverseDepth) {
        GpuTexture depth = currentDepthTexture();
        return PipelineCache.adapt(source, vanillaReverseDepth != reverseDepth,
                depth != null, depth != null && depth.getFormat().hasStencilAspect(),
                stencilTest ? PipelineCache.stencil(stencilFunc, stencilRef, stencilReadMask,
                        stencilWriteMask, stencilSfail, stencilDpfail, stencilDppass) : null);
    }

    @Override
    public void enableDepthTest() {
        depthTest = true;
    }

    @Override
    public void disableDepthTest() {
        depthTest = false;
    }

    @Override
    public void setDepthFunc(int func) {
        depthFunc = func;
    }

    @Override
    public void setDepthMask(boolean write) {
        depthMask = write;
    }

    @Override
    public boolean isDepthTestEnabled() {
        return depthTest;
    }

    @Override
    public boolean isDepthMaskEnabled() {
        return depthMask;
    }

    @Override
    public void enableBlend() {
        blend = true;
    }

    @Override
    public void setBlendFunc(int srcFactor, int dstFactor) {
        srcRgb = srcFactor;
        dstRgb = dstFactor;
        // GlStateManager._blendFunc historically left the alpha factors at
        // their last separate setting; keep AUI's standard alpha setup.
        srcAlpha = GL11.GL_ONE;
        dstAlpha = GL11.GL_ONE_MINUS_SRC_ALPHA;
    }

    @Override
    public void setBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        this.srcRgb = srcRgb;
        this.dstRgb = dstRgb;
        this.srcAlpha = srcAlpha;
        this.dstAlpha = dstAlpha;
    }

    @Override
    public void disableBlend() {
        blend = false;
    }

    @Override
    public void enableCull() {
        cull = true;
    }

    @Override
    public void disableCull() {
        cull = false;
    }

    @Override
    public boolean isCullEnabled() {
        return cull;
    }

    @Override
    public void enablePolygonOffset() {
        polygonOffset = true;
    }

    @Override
    public void disablePolygonOffset() {
        polygonOffset = false;
    }

    @Override
    public void polygonOffset(float factor, float units) {
        biasScale = factor;
        biasUnits = units;
    }

    @Override
    public void enableScissorTest() {
        scissorEnabled = true;
    }

    @Override
    public void scissorBox(int x, int y, int width, int height) {
        scissorX = x;
        scissorY = y;
        scissorWidth = width;
        scissorHeight = height;
    }

    @Override
    public void disableScissorTest() {
        scissorEnabled = false;
    }

    /** Snapshot of the current AUI clip, since 26.4 scissor state is per render pass. */
    public ScissorState snapshotScissor() {
        ScissorState state = new ScissorState();
        if (scissorEnabled) state.enable(scissorX, scissorY, scissorWidth, scissorHeight);
        return state;
    }

    public void restoreScissor(ScissorState state) {
        scissorEnabled = state.enabled();
        if (state.enabled()) {
            scissorX = state.x();
            scissorY = state.y();
            scissorWidth = state.width();
            scissorHeight = state.height();
        }
    }

    // ------------------------------------------------------------------
    // Stencil (NeoForge 26.3 carries it inside DepthStencilState)
    // ------------------------------------------------------------------

    @Override
    public void enableStencilTest() {
        stencilTest = true;
    }

    @Override
    public void disableStencilTest() {
        stencilTest = false;
    }

    @Override
    public void setStencilMask(int mask) {
        stencilWriteMask = mask;
    }

    @Override
    public void setStencilFunc(int func, int ref, int mask) {
        stencilFunc = func;
        stencilRef = ref;
        stencilReadMask = mask;
    }

    @Override
    public void setStencilOp(int sfail, int dpfail, int dppass) {
        stencilSfail = sfail;
        stencilDpfail = dpfail;
        stencilDppass = dppass;
    }

    @Override
    public void clearStencilBuffer() {
        GpuTexture depthTexture = currentDepthTexture();
        if (depthTexture == null || !depthTexture.getFormat().hasStencilAspect()) return;
        // 26.3's clearStencilTexture forces the GL stencil write mask to -1 itself,
        // so the 26.1 GlStateManager._stencilMask(0xFF) pre-step is no longer needed.
        RenderSystem.getDevice().createCommandEncoder().clearStencilTexture(depthTexture, (byte) 0);
    }

    @Override
    public void clearDepthBuffer() {
        GpuTexture depthTexture = currentDepthTexture();
        if (depthTexture != null) {
            RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(depthTexture, reverseDepth ? 0.0 : 1.0);
        }
    }

    @Override
    public void setColorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        colorWriteMask = (red ? 1 : 0) | (green ? 2 : 0) | (blue ? 4 : 0) | (alpha ? 8 : 0);
    }

    @Override
    public boolean isOnRenderThread() {
        try {
            return RenderSystem.isOnRenderThread();
        } catch (RuntimeException | LinkageError ignored) {
            return true;
        }
    }

    @Override
    public void recordRenderCall(Runnable task) {
        if (isOnRenderThread()) {
            task.run();
            return;
        }
        // The client main thread is the render thread; queue for the next tick.
        Minecraft.getInstance().execute(task);
    }

    @Override
    public String getGLVersionString() {
        // Never invoke raw LWJGL GL11.glGetString directly on 26.4: on the Vulkan
        // backend (and in headless runs) no OpenGL context is current, and LWJGL
        // aborts the JVM in native code instead of throwing a Java exception.
        try {
            GpuDevice device = RenderSystem.tryGetDevice();
            if (device == null) return null;
            DeviceInfo info = device.getDeviceInfo();
            if (info == null || !"OpenGL".equalsIgnoreCase(info.backendName())) return null;
            return info.driverInfo();
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    @Override
    public boolean supportsStencil() {
        // 26.4 renderpearl supports D32_FLOAT_S8_UINT on AUI's own PIP and
        // offscreen targets while the main render target stays D32_FLOAT for
        // vanilla RenderPassLayouts.COLOR_DEPTH compatibility. Live per-target
        // stencil presence is checked dynamically by currentTargetHasStencil().
        return true;
    }

    @Override
    public void flushSharedBuffers() {
        // 26.3 has no shared MultiBufferSource: every image/text batch is drawn by
        // flushTextureBatch through its own explicit pass, so there is nothing left to
        // end here. Keep the frame statistic — per-item drawing multiplies the call
        // count and issue #95 tracks it.
        RenderBatchStats.recordSharedFlush();
    }

    // ------------------------------------------------------------------
    // Shaders / filter uniforms
    // ------------------------------------------------------------------

    @Override
    public void setShader(Object shader) {
        currentShader = (RenderPipeline) shader;
    }

    @Override
    public void setPositionColorShader() {
        currentShader = null;
    }

    @Override
    public void setShaderColor(float a, float r, float g, float b) {
    }

    @Override
    public Object getFilterShader() {
        return PipelineRegistry.getFilter();
    }

    @Override
    public Object getFilterBlurShader() {
        return PipelineRegistry.getFilterBlur();
    }

    @Override
    public Object getFilterBlendShader() {
        return PipelineRegistry.getFilterBlend();
    }

    @Override
    public Object getFilterMaskShader(boolean luminance) {
        return luminance ? PipelineRegistry.getFilterMaskLum() : PipelineRegistry.getFilterMask();
    }

    @Override
    public Object getFilterMaskMergeShader(MaskCompositeOp op) {
        return switch (op) {
            case INTERSECT -> PipelineRegistry.getFilterMaskIntersect();
            case SUBTRACT -> PipelineRegistry.getFilterMaskSubtract();
            case EXCLUDE -> PipelineRegistry.getFilterMaskExclude();
        };
    }

    @Override
    public void setShaderUniformFloat(String name, float value) {
        switch (name) {
            case "Brightness" -> brightness = value;
            case "Contrast" -> contrast = value;
            case "Saturate" -> saturate = value;
            case "Sepia" -> sepia = value;
            case "Grayscale" -> grayscale = value;
            case "Invert" -> invert = value;
            case "HueRotate" -> hueRotate = value;
            case "Opacity" -> opacity = value;
            case "ForceAlpha" -> forceAlpha = value;
            case "ClipEnabled" -> clipEnabled = value;
            case "DynamicRangeLimit" -> dynamicRangeLimit = value;
            case "Radius" -> radius = value;
            case "BlendMode" -> blendMode = value;
            default -> {
            }
        }
    }

    @Override
    public void setShaderUniform2f(String name, float a, float b) {
        switch (name) {
            case "ShadowOffset" -> {
                shadowOffsetX = a;
                shadowOffsetY = b;
            }
            case "UvPerGuiPixel" -> {
                uvPerGuiX = a;
                uvPerGuiY = b;
            }
            case "GuiSize" -> {
                guiWidth = a;
                guiHeight = b;
            }
            case "InSize" -> {
                inputWidth = a;
                inputHeight = b;
            }
            case "Direction" -> {
                directionX = a;
                directionY = b;
            }
            default -> {
            }
        }
    }

    @Override
    public void setShaderUniform3f(String name, float a, float b, float c) {
    }

    private final BackgroundUniforms backgroundUniforms = new BackgroundUniforms();
    private GpuBuffer backgroundUniformBuffer;

    @Override
    public Object getBackgroundShader() {
        return BackgroundPipelines.shader();
    }

    @Override
    public RenderStateScope pushBackgroundTarget(FboHandle target) {
        RenderTarget previousTarget = OutputTargets.currentTarget();
        RenderStateScope state = pushFilterRenderState();
        boolean previousStencil = stencilTest;
        ScissorState scissor = snapshotScissor();
        var modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.identity();
        if (target != null) bindWrite(target, true);
        disableScissorTest();
        disableStencilTest();
        return () -> {
            OutputTargets.setCurrent(previousTarget);
            modelView.popMatrix();
            stencilTest = previousStencil;
            restoreScissor(scissor);
            state.close();
        };
    }

    private GpuBuffer updateBackgroundUniforms() {
        int size = BackgroundUniforms.VECTOR_COUNT * 16;
        if (backgroundUniformBuffer == null) {
            backgroundUniformBuffer = RenderSystem.getDevice().createBuffer(() -> "apricityui_background_uniforms",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, size);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(size);
            backgroundUniforms.write(data);
            data.flip();
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(backgroundUniformBuffer.slice(), data);
        }
        return backgroundUniformBuffer;
    }

    @Override
    public void setShaderUniform4f(String name, float a, float b, float c, float d) {
        if (backgroundUniforms.set(name, a, b, c, d)) return;
        switch (name) {
            case "ShadowColor" -> {
                shadowColorR = a;
                shadowColorG = b;
                shadowColorB = c;
                shadowColorA = d;
            }
            case "ClipRect" -> {
                clipX = a;
                clipY = b;
                clipWidth = c;
                clipHeight = d;
            }
            case "ClipRadii" -> {
                clipRadiusTopLeft = a;
                clipRadiusTopRight = b;
                clipRadiusBottomRight = c;
                clipRadiusBottomLeft = d;
            }
            case "ClipRadiiY" -> {
                clipRadiusTopLeftY = a;
                clipRadiusTopRightY = b;
                clipRadiusBottomRightY = c;
                clipRadiusBottomLeftY = d;
            }
            default -> {
            }
        }
    }

    @Override
    public void setShaderUniformI(String name, int value) {
    }

    // ------------------------------------------------------------------
    // Immediate meshes
    // ------------------------------------------------------------------

    @Override
    public MeshBuilder beginMesh(MeshMode mode, MeshFormat format) {
        VertexFormat vertexFormat = format == MeshFormat.POSITION
                ? DefaultVertexFormat.POSITION
                : format == MeshFormat.POSITION_TEX
                  ? DefaultVertexFormat.POSITION_TEX
                  : DefaultVertexFormat.POSITION_COLOR;
        // 26.3 replaced VertexFormat.Mode with PrimitiveTopology.
        PrimitiveTopology topology = mode == MeshMode.QUADS
                ? PrimitiveTopology.QUADS
                : PrimitiveTopology.TRIANGLES;
        // Match vanilla GuiRenderer: reuse the native byte-buffer allocator
        // while creating a short-lived format/mode view for each mesh.
        return MeshBuilder.of(new MeshHandle(new BufferBuilder(meshByteBuffer, topology, vertexFormat), vertexFormat));
    }

    @Override
    public void emitVertex(Object mesh, Matrix4f mat, float x, float y, float z,
                           int r, int g, int b, int a) {
        Vector3f pos = mat.transformPosition(x, y, z, new Vector3f());
        MeshHandle handle = (MeshHandle) mesh;
        handle.builder().addVertex(pos.x, pos.y, pos.z).setColor(r, g, b, a);
    }

    @Override
    public void emitVertexUV(Object mesh, Matrix4f mat, float x, float y, float z, float u, float v) {
        Vector3f pos = mat.transformPosition(x, y, z, new Vector3f());
        MeshHandle handle = (MeshHandle) mesh;
        handle.builder().addVertex(pos.x, pos.y, pos.z).setUv(u, v);
    }

    @Override
    public void submitMesh(Object mesh) {
        MeshHandle handle = (MeshHandle) mesh;
        BufferBuilder buffer = handle.builder();
        MeshData meshData;
        try {
            meshData = buffer.build();
        } catch (IllegalStateException ignored) {
            return;
        }
        if (meshData == null) return;
        try {
            if (currentShader != null) {
                drawWithPass(currentShader, meshData, handle.format());
            } else {
                MeshData.DrawState state = meshData.drawState();
                // Draw through an explicit pass so the mesh follows AUI's logical
                // target; a RenderType draw would need a caller-supplied pass and
                // cannot carry the FilterParams uniform.
                RenderPipeline pipeline = PipelineCache.pipeline(
                        handle.format(), state.primitiveTopology(), depthTest, depthFunc, depthMask, blend,
                        srcRgb, dstRgb, srcAlpha, dstAlpha, cull, polygonOffset, biasScale, biasUnits,
                        colorWriteMask,
                        stencilTest, stencilFunc, stencilRef, stencilReadMask, stencilWriteMask,
                        stencilSfail, stencilDpfail, stencilDppass);
                drawWithPass(pipeline, meshData, handle.format());
            }
        } finally {
            meshData.close();
        }
    }

    /**
     * Draws a mesh with one of AUI's custom pipelines (filter composite, blur
     * passes, texture copies) through an explicit {@link RenderPass}, binding
     * the std140 {@code FilterParams} block and the Sampler0/Sampler1 views.
     *
     * <p>26.3 has no output override: the pass created over
     * {@link OutputTargets#currentTarget()} is the destination, so the PIP renderer
     * only has to install its own target there.</p>
     */
    private void drawWithPass(RenderPipeline pipeline, MeshData meshData, VertexFormat format) {
        boolean backgroundPipeline = currentShader == BackgroundPipelines.shader();
        if (backgroundPipeline) {
            MeshData.DrawState draw = meshData.drawState();
            pipeline = BackgroundPipelines.adapt(PipelineCache.pipeline(
                    format, draw.primitiveTopology(), depthTest, depthFunc, depthMask, blend,
                    srcRgb, dstRgb, srcAlpha, dstAlpha, cull, polygonOffset, biasScale, biasUnits,
                    colorWriteMask, stencilTest, stencilFunc, stencilRef, stencilReadMask, stencilWriteMask,
                    stencilSfail, stencilDpfail, stencilDppass));
        }
        boolean filterPipeline = pipeline == PipelineRegistry.getFilter()
                || pipeline == PipelineRegistry.getFilterBlur()
                || pipeline == PipelineRegistry.getFilterBlend();
        boolean compositePipeline = pipeline == PipelineRegistry.getFilter()
                || pipeline == PipelineRegistry.getFilterBlend();
        RenderTarget output = OutputTargets.currentTarget();
        if (output == null) return;
        GpuTextureView colorView = output.getColorTextureView();
        GpuTextureView depthView = output.hasDepth() ? output.getDepthTextureView() : null;
        if (colorView == null) return;

        MeshData.DrawState state = meshData.drawState();
        GpuBuffer vertexBuffer = uploadMeshVertices(meshData, "apricityui_mesh");

        // 26.3 keeps one command encoder and forbids issuing commands while a pass is
        // open; upload the std140 block before creating the pass (same ordering as 26.1).
        GpuBuffer uniforms = filterPipeline ? updateFilterUniforms() : null;
        GpuBuffer backgroundParams = backgroundPipeline ? updateBackgroundUniforms() : null;
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(
                RenderSystem.getModelViewMatrixCopy(),
                new Vector4f(1, 1, 1, 1), new Vector3f(), new Matrix4f());
        ScissorState scissor = snapshotScissor();
        // 26.4 validates the scissor against the pass render area and rejects
        // empty or out-of-bounds rectangles instead of clipping them silently.
        // Elements scrolled past the viewport can produce either, so clamp here
        // and drop fully clipped draws.
        if (scissor.enabled()) {
            int scissorX = Math.max(0, scissor.x());
            int scissorY = Math.max(0, scissor.y());
            int scissorWidth = Math.min(output.width, scissor.x() + scissor.width()) - scissorX;
            int scissorHeight = Math.min(output.height, scissor.y() + scissor.height()) - scissorY;
            if (scissorWidth <= 0 || scissorHeight <= 0) return;
            ScissorState clamped = new ScissorState();
            clamped.enable(scissorX, scissorY, scissorWidth, scissorHeight);
            scissor = clamped;
        }

        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "apricityui_mesh", passLayout(output), colorView, Optional.empty(),
                depthView, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(adaptPipeline(pipeline, false), pass.activeSubpass()));
            if (uniforms != null) pass.setUniform("FilterParams", uniforms);
            if (backgroundParams != null) pass.setUniform("BackgroundParams", backgroundParams);
            if (scissor.enabled()) {
                // Every pass starts with its render area as the scissor, so AUI's
                // clip rectangles have to be re-issued per draw. Dropping this makes
                // element fills ignore their clip (overflow/rounded masks leak) while
                // the text and image batches — which carry the scissor inside their
                // prepared RenderType — stay clipped.
                pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
            }
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            // Only textured meshes may sample Sampler0; a leftover view from an
            // earlier image/filter pass would otherwise tint plain colour meshes.
            boolean textured = format == DefaultVertexFormat.POSITION_TEX;
            if (textured && samplers[0] != null) {
                // 26.3 binds sampler state together with the view.
                pass.setUniform("Sampler0", samplers[0],
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            }
            if (compositePipeline && samplers[1] != null) {
                pass.setUniform("Sampler1", samplers[1],
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            }
            pass.setVertexBuffer(0, vertexBuffer.slice());
            AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(state.primitiveTopology());
            pass.setIndexBuffer(indices.getBuffer(state.indexCount()), indices.type());
            // 26.3 argument order: (indexCount, instanceCount, firstIndex, vertexOffset, firstInstance).
            pass.drawIndexed(state.indexCount(), 1, 0, 0, 0);
        }
    }

    /**
     * Uploads a mesh's vertex data into the shared upload arena, growing it on demand.
     */
    private GpuBuffer uploadMeshVertices(MeshData meshData, String label) {
        GpuDevice device = RenderSystem.getDevice();
        ByteBuffer vertices = meshData.vertexBuffer();
        long needed = vertices.remaining();
        if (meshVertexBuffer == null || meshVertexCapacity < needed) {
            if (meshVertexBuffer != null) meshVertexBuffer.close();
            meshVertexBuffer = device.createBuffer(() -> label,
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, needed);
            meshVertexCapacity = needed;
        }
        device.createCommandEncoder().writeToBuffer(meshVertexBuffer.slice(0L, needed), vertices);
        return meshVertexBuffer;
    }

    private GpuBuffer updateFilterUniforms() {
        final int size = 10 * 16;
        if (filterUniformBuffer == null || filterUniformBuffer.size() < size) {
            if (filterUniformBuffer != null) filterUniformBuffer.close();
            filterUniformBuffer = RenderSystem.getDevice().createBuffer(
                    () -> "apricityui_filter_uniforms",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST,
                    size);
        }
        // 26.3 removed CommandEncoder#mapBuffer: a one-shot upload through the encoder
        // is the backend-neutral replacement (both backends copy the bytes immediately).
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = Std140Builder.onStack(stack, size)
                    .putVec4(brightness, grayscale, invert, hueRotate)
                    .putVec4(opacity, forceAlpha, clipEnabled,
                            currentShader == PipelineRegistry.getFilterBlend() ? blendMode : radius)
                    .putVec4(shadowOffsetX, shadowOffsetY, uvPerGuiX, uvPerGuiY)
                    .putVec4(guiWidth, guiHeight, inputWidth, inputHeight)
                    .putVec4(shadowColorR, shadowColorG, shadowColorB, shadowColorA)
                    .putVec4(clipX, clipY, clipWidth, clipHeight)
                    .putVec4(clipRadiusTopLeft, clipRadiusTopRight,
                            clipRadiusBottomRight, clipRadiusBottomLeft)
                    .putVec4(clipRadiusTopLeftY, clipRadiusTopRightY,
                            clipRadiusBottomRightY, clipRadiusBottomLeftY)
                    .putVec4(directionX, directionY, 0.0f, 0.0f)
                    .putVec4(contrast, saturate, sepia, dynamicRangeLimit)
                    .get();
            RenderSystem.getDevice().createCommandEncoder()
                    .writeToBuffer(filterUniformBuffer.slice(), data);
        }
        return filterUniformBuffer;
    }

    // ------------------------------------------------------------------
    // Batched textured quads (images)
    // ------------------------------------------------------------------

    @Override
    public Object beginTextureBatch(RenderHandle render) {
        RenderType renderType = render == null ? null : render.<RenderType>as();
        // 26.3 dropped MultiBufferSource: every batch owns its vertex data and is
        // drawn by flushTextureBatch in one explicit pass.
        BufferBuilder builder = new BufferBuilder(imageByteBuffer,
                PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        return new TextureBatch(builder, renderType);
    }

    @Override
    public void emitTextureQuad(Object batch, Matrix4f mat, float x, float y, float width, float height,
                                float u0, float v0, float u1, float v1) {
        emitTextureQuad(batch, mat, x, y, width, height, u0, v0, u1, v1, 0xFFFFFFFF);
    }

    @Override
    public void emitTextureQuad(Object batch, Matrix4f mat, float x, float y, float width, float height,
                                float u0, float v0, float u1, float v1, int colorArgb) {
        TextureBatch handle = (TextureBatch) batch;
        BufferBuilder builder = handle.builder();
        int a = (colorArgb >>> 24) & 0xFF;
        int r = (colorArgb >>> 16) & 0xFF;
        int g = (colorArgb >>> 8) & 0xFF;
        int b = colorArgb & 0xFF;
        builder.addVertex(mat.transformPosition(x, y + height, 0, new Vector3f()))
                .setColor(r, g, b, a).setUv(u0, v1);
        builder.addVertex(mat.transformPosition(x + width, y + height, 0, new Vector3f()))
                .setColor(r, g, b, a).setUv(u1, v1);
        builder.addVertex(mat.transformPosition(x + width, y, 0, new Vector3f()))
                .setColor(r, g, b, a).setUv(u1, v0);
        builder.addVertex(mat.transformPosition(x, y, 0, new Vector3f()))
                .setColor(r, g, b, a).setUv(u0, v0);
    }

    @Override
    public void flushTextureBatch(Object batch, RenderHandle render) {
        TextureBatch handle = (TextureBatch) batch;
        MeshData meshData;
        try {
            meshData = handle.builder().build();
        } catch (IllegalStateException ignored) {
            return;
        }
        if (meshData == null) return;
        try {
            RenderType renderType = handle.renderType();
            // Always finish the build: an abandoned result would leave its vertices in
            // the shared arena and the next batch's result would inherit them.
            if (renderType != null) drawTextureMesh(renderType, meshData);
        } finally {
            meshData.close();
        }
    }

    /**
     * Draws queued image quads in one pass built from {@code renderType.prepare()}:
     * the prepared type carries the pipeline, the {@code DynamicTransforms} slice
     * (model-view + texture matrix) and the Sampler0 view/sampler pair, which is
     * exactly what the 26.1 {@code RenderType.draw} bound internally.
     */
    private void drawTextureMesh(RenderType renderType, MeshData meshData) {
        MeshData.DrawState state = meshData.drawState();
        if (state.indexCount() <= 0) return;
        RenderTarget output = OutputTargets.currentTarget();
        if (output == null) return;
        GpuTextureView colorView = output.getColorTextureView();
        GpuTextureView depthView = output.hasDepth() ? output.getDepthTextureView() : null;
        if (colorView == null) return;

        // 26.4 passes own their scissor; clamp our clip to the pass area and
        // enable it before drawing this batch.
        ScissorState scissor = snapshotScissor();
        int scissorX = 0, scissorY = 0, scissorWidth = output.width, scissorHeight = output.height;
        if (scissor.enabled()) {
            scissorX = Math.max(0, scissor.x());
            scissorY = Math.max(0, scissor.y());
            scissorWidth = Math.min(output.width, scissor.x() + scissor.width()) - scissorX;
            scissorHeight = Math.min(output.height, scissor.y() + scissor.height()) - scissorY;
            if (scissorWidth <= 0 || scissorHeight <= 0) return;
        }
        GpuBuffer vertexBuffer = uploadMeshVertices(meshData, "apricityui_image");
        AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(state.primitiveTopology());
        // Grow (and possibly switch SHORT->INT) before snapshotting the type.
        indices.getBuffer(state.indexCount());
        StagedVertexBuffer.ExecuteInfo info = new StagedVertexBuffer.ExecuteInfo(
                vertexBuffer, null, indices.type(), 0, 0, state.indexCount(), state.primitiveTopology());
        PreparedRenderType original = renderType.prepare();
        PreparedRenderType prepared = new PreparedRenderType(original.name(),
                stage -> {
                    RenderPipeline source = original.pipelineProvider().apply(stage);
                    return source == null ? null : adaptPipeline(source, false);
                },
                original.dynamicTransforms(), original.textures());
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "apricityui_image", passLayout(output), colorView, Optional.empty(),
                depthView, OptionalDouble.empty())) {
            if (scissor.enabled()) pass.enableScissor(scissorX, scissorY, scissorWidth, scissorHeight);
            prepared.drawFromBuffer(info, pass);
        }
    }

    // ------------------------------------------------------------------
    // Render targets
    // ------------------------------------------------------------------

    @Override
    public FboHandle createOffscreenTarget(int width, int height, boolean useDepth) {
        // 26.3 takes formats instead of booleans. Stencil rides along with depth so
        // Mask's stencil path also works inside filter ping-pong targets (rounded
        // clips on filtered content).
        GpuFormat depthFormat = useDepth ? GpuFormat.D32_FLOAT_S8_UINT : null;
        TextureTarget target = new TextureTarget("apricityui_filter", width, height,
                GpuFormat.RGBA8_UNORM, depthFormat);
        return FboHandle.of(target, width, height);
    }

    @Override
    public FboHandle getMainRenderTarget() {
        // 26.3 only reaches the window target through GameRenderer, and the root AUI is
        // currently drawing into is whatever OutputTargets holds: common caches this
        // handle as the base of its filter stack (FilterRenderer), so during a PIP
        // render it must resolve to the PIP target that OutputTargets was pointed at,
        // otherwise every "restore the parent" write would strand the rest of the frame
        // on the window framebuffer.
        RenderTarget target = OutputTargets.currentTarget();
        if (target == null) {
            try {
                target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
            } catch (RuntimeException | LinkageError ignored) {
                // Early init / headless: report an empty handle instead of killing the
                // frame; callers treat width <= 0 as "nothing to draw into".
                return FboHandle.of(null, 0, 0);
            }
        }
        return FboHandle.of(target, target.width, target.height);
    }

    @Override
    public void enableStencil(FboHandle target) {
        // The main target stays D32_FLOAT for vanilla RenderPassLayouts.COLOR_DEPTH
        // compatibility, while AUI's own PIP and offscreen targets are created
        // with D32_FLOAT_S8_UINT. 26.4 cannot add an attachment to a live
        // RenderTarget, so nothing is retrofitted here.
    }

    @Override
    public void destroyBuffers(FboHandle target) {
        RenderTarget renderTarget = target.as();
        renderTarget.destroyBuffers();
    }

    @Override
    public void clear(FboHandle target, float r, float g, float b, float a) {
        RenderTarget renderTarget = target.as();
        GpuTexture color = renderTarget.getColorTexture();
        if (color == null) return;
        // 26.3 clears take a Vector4fc instead of a packed ARGB int.
        Vector4f clearColor = new Vector4f(r, g, b, a);
        GpuTexture depth = renderTarget.getDepthTexture();
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        if (depth != null) {
            // AUI keeps its own targets in the classic convention (depth 1.0). The
            // vanilla window target is never cleared through the SPI, so its
            // reverse-Z 0.0 clear is left to vanilla.
            encoder.clearColorAndDepthTextures(color, clearColor, depth, 1.0);
            if (depth.getFormat().hasStencilAspect()) {
                encoder.clearStencilTexture(depth, (byte) 0);
            }
        } else {
            encoder.clearColorTexture(color, clearColor);
        }
    }

    @Override
    public void bindWrite(FboHandle target, boolean setViewport) {
        // 26.3 passes bind their own viewport and the encoder resets the scissor per
        // pass; only the logical target bookkeeping is left.
        OutputTargets.setCurrent(target.as());
    }

    @Override
    public void bindColorTexture(FboHandle target, int unit) {
        if (unit < 0 || unit >= samplers.length) return;
        RenderTarget renderTarget = target.as();
        samplers[unit] = renderTarget.getColorTextureView();
    }

    @Override
    public void drawOffscreenTexture(Matrix4f matrix, FboHandle target, float width, float height) {
        RenderStateScope state = pushFilterRenderState();
        try {
            bindColorTexture(target, 0);
            setPositionColorShader();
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
        return new PipelineFilterState();
    }

    /**
     * 26.3 has no "publish this attachment to samplers" command: the 26.1 readback
     * existed to defeat a driver-level sampler-cache stall that no engine call can
     * reproduce. The engine copy used by {@link #blitFramebuffer} goes through the
     * same DSA blit path the old workaround hand-rolled, so the workaround is dropped
     * rather than re-implemented against backend-internal GL classes.
     */
    @Override
    public void resolveTarget(FboHandle target) {
    }

    @Override
    public void blitFramebuffer(FboHandle source, FboHandle target,
                                int srcX0, int srcY0, int srcX1, int srcY1) {
        RenderTarget src = source.as();
        RenderTarget dst = target.as();
        // No output override in 26.3: the source target's own colour view is the
        // snapshot. The PIP renderer owns its target, so it carries COPY_SRC.
        GpuTextureView sourceView = src.getColorTextureView();
        GpuTexture sourceTexture = sourceView == null ? null : sourceView.texture();
        GpuTexture destinationTexture = dst.getColorTexture();
        if (sourceView == null || sourceTexture == null || destinationTexture == null) return;
        int sourceWidth = sourceTexture.getWidth(0);
        int sourceHeight = sourceTexture.getHeight(0);
        int destinationWidth = destinationTexture.getWidth(0);
        int destinationHeight = destinationTexture.getHeight(0);
        int boundedSrcX0 = Math.max(0, Math.min(srcX0, sourceWidth));
        int boundedSrcY0 = Math.max(0, Math.min(srcY0, sourceHeight));
        int boundedSrcX1 = Math.max(boundedSrcX0, Math.min(srcX1, sourceWidth));
        int boundedSrcY1 = Math.max(boundedSrcY0, Math.min(srcY1, sourceHeight));
        int copyW = boundedSrcX1 - boundedSrcX0;
        int copyH = boundedSrcY1 - boundedSrcY0;
        if (copyW <= 0 || copyH <= 0 || destinationWidth <= 0 || destinationHeight <= 0) return;

        boolean canCopy = (sourceTexture.usage() & GpuTexture.USAGE_COPY_SRC) != 0
                && (destinationTexture.usage() & GpuTexture.USAGE_COPY_DST) != 0
                && copyW == destinationWidth
                && copyH == destinationHeight;
        if (canCopy) {
            // 26.3 argument order: (src, dst, mipLevel, destX, destY, srcX, srcY, width, height).
            RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(
                    sourceTexture, destinationTexture, 0,
                    0, 0, boundedSrcX0, boundedSrcY0, copyW, copyH);
            return;
        }

        // A 1:1 copy is unavailable (scaled blit, or a texture without COPY_SRC —
        // vanilla's PIP texture is usage 13): render a scaled region through a sampler.
        drawTextureRegion(sourceView, sourceTexture, dst,
                boundedSrcX0, boundedSrcY0, boundedSrcX1, boundedSrcY1);
    }

    private void drawTextureRegion(GpuTextureView sourceView, GpuTexture sourceTexture,
                                   RenderTarget destination, int sourceX0, int sourceY0,
                                   int sourceX1, int sourceY1) {
        GpuTexture destinationTexture = destination.getColorTexture();
        if (sourceView == null || sourceTexture == null || destinationTexture == null) return;

        RenderTarget previousTarget = OutputTargets.explicitTarget();
        RenderPipeline previousShader = currentShader;
        GpuTextureView previousSampler0 = samplers[0];
        GpuTextureView previousSampler1 = samplers[1];
        Matrix4f previousProjection = new Matrix4f(projection);
        ScissorState previousScissor = snapshotScissor();
        var modelView = RenderSystem.getModelViewStack();

        RenderSystem.getDevice().createCommandEncoder()
                .clearColorTexture(destinationTexture, new Vector4f(0, 0, 0, 0));
        OutputTargets.setCurrent(destination);
        currentShader = PipelineRegistry.getFilterCopy();
        samplers[0] = sourceView;

        boolean modelViewPushed = false;
        boolean previousStencil = stencilTest;
        try {
            stencilTest = false;
            disableScissorTest();
            setProjectionMatrix(new Matrix4f().setOrtho(
                    0, destination.width, destination.height, 0, -1000, 1000));
            modelView.pushMatrix();
            modelView.identity();
            modelViewPushed = true;

            float textureWidth = Math.max(1.0f, sourceTexture.getWidth(0));
            float textureHeight = Math.max(1.0f, sourceTexture.getHeight(0));
            float u0 = sourceX0 / textureWidth;
            float u1 = sourceX1 / textureWidth;
            float v0 = sourceY0 / textureHeight;
            float v1 = sourceY1 / textureHeight;
            MeshBuilder mesh = beginMesh(MeshMode.QUADS, MeshFormat.POSITION_TEX);
            Matrix4f identity = new Matrix4f();
            mesh.vertexUV(identity, 0, destination.height, 0, u0, v0);
            mesh.vertexUV(identity, destination.width, destination.height, 0, u1, v0);
            mesh.vertexUV(identity, destination.width, 0, 0, u1, v1);
            mesh.vertexUV(identity, 0, 0, 0, u0, v1);
            mesh.submit();
        } finally {
            stencilTest = previousStencil;
            if (modelViewPushed) modelView.popMatrix();
            restoreScissor(previousScissor);
            setProjectionMatrix(previousProjection);
            currentShader = previousShader;
            samplers[0] = previousSampler0;
            samplers[1] = previousSampler1;
            OutputTargets.setCurrent(previousTarget);
        }
    }

    @Override
    public boolean currentTargetHasStencil() {
        // The live target may be a PIP or filter target installed in OutputTargets;
        // answer from whatever is installed, since the pass writes there.
        GpuTexture depthTexture = currentDepthTexture();
        return depthTexture != null && depthTexture.getFormat().hasStencilAspect();
    }

    private GpuTexture currentDepthTexture() {
        RenderTarget target = OutputTargets.currentTarget();
        if (target == null || !target.hasDepth()) return null;
        return target.getDepthTexture();
    }

    @Override
    public Object createDynamicTexture(String name, Object nativeImage, boolean linear) {
        return new SampledDynamicTexture(name, (NativeImage) nativeImage, linear);
    }

    // ------------------------------------------------------------------
    // Textures
    // ------------------------------------------------------------------

    @Override
    public void uploadTextureRegion(Object texture, Object nativeImage, int x, int y,
                                    int width, int height, boolean linear) {
        SampledDynamicTexture dynamic = (SampledDynamicTexture) texture;
        GpuTexture gpuTexture = dynamic.getTexture();
        if (gpuTexture == null) return;
        NativeImage image = (NativeImage) nativeImage;
        if (!RenderCompatibility.regionFits(
                image.getWidth(), image.getHeight(), x, y, width, height)
                || !RenderCompatibility.regionFits(
                gpuTexture.getWidth(0), gpuTexture.getHeight(0), x, y, width, height)) return;
        dynamic.setLinear(linear);
        // The old row loop changed position before resetting the previous row's
        // limit. Independent slices remove that bug; NativeImage's buffer is valid.
        int bytes = Math.toIntExact((long) width * height * 4);
        ByteBuffer packed = MemoryUtil.memAlloc(bytes);
        try {
            RenderCompatibility.packRegion(image.getPixelBytes(),
                    image.getWidth(), image.getHeight(), x, y, width, height, packed);
            RenderSystem.getDevice().createCommandEncoder()
                    .writeToTexture(gpuTexture, packed, 0, 0, x, y, width, height);
        } finally {
            MemoryUtil.memFree(packed);
        }
    }

    @Override
    public boolean uploadTexturePixels(Object texture, ByteBuffer pixels, int byteOffset,
                                       int x, int y, int width, int height) {
        GpuTexture gpuTexture = ((SampledDynamicTexture) texture).getTexture();
        if (gpuTexture == null || !RenderCompatibility.regionFits(
                gpuTexture.getWidth(0), gpuTexture.getHeight(0), x, y, width, height)) return false;
        ByteBuffer upload;
        try {
            upload = RenderCompatibility.pixels(pixels, byteOffset, width, height);
        } catch (IllegalArgumentException exception) {
            return false;
        }
        RenderSystem.getDevice().createCommandEncoder().writeToTexture(
                gpuTexture, upload, 0, 0, x, y, width, height);
        return true;
    }

    @Override
    public Object createDynamicTexture(String name, int width, int height, boolean linear) {
        return new SampledDynamicTexture(name, width, height, linear);
    }

    @Override
    public void drawScreenTexture(Object graphics, Object texture, Object location,
                                  int x, int y, int width, int height, float alpha) {
        SampledDynamicTexture dynamic = (SampledDynamicTexture) texture;
        GpuTextureView view = dynamic.getTextureView();
        GpuSampler sampler = dynamic.getSampler();
        if (view == null || sampler == null) return;
        GuiGraphicsExtractor extractor = (GuiGraphicsExtractor) graphics;
        // CPU uploads have their first row at V=0 (unlike framebuffer textures).
        extractor.submitGuiElementRenderState(new BlitRenderState(
                GuiPipeline.TEXTURED,
                TextureSetup.singleTexture(view, sampler),
                new Matrix3x2f(extractor.pose()), x, y, x + width, y + height,
                0, 1, 0, 1, ARGB.white(Math.max(0, Math.min(1, alpha))),
                extractor.peekScissorStack()));
    }

    @Override
    public void closeTexture(Object texture) {
        ((SampledDynamicTexture) texture).close();
    }

    @Override
    public void registerTexture(Object texture, Object location) {
        Identifier id = (Identifier) location;
        Object previous = registeredTextures.put(id, texture);
        if (previous != null && previous != texture) closeTexture(previous);
        TextureHandle handle = (TextureHandle) texture;
        ExternalTextureProvider.Dumper dumper = (identifier, directory) -> {
            if (texture instanceof SampledDynamicTexture dynamic) dynamic.dump(identifier, directory);
        };
        Minecraft.getInstance().getTextureManager()
                .registerProvider(id, new ExternalTextureProvider(handle, dumper));
    }

    @Override
    public void releaseTexture(Object location) {
        Identifier id = (Identifier) location;
        Minecraft.getInstance().getTextureManager().release(id);
        Object texture = registeredTextures.remove(id);
        if (texture != null) closeTexture(texture);
    }

    private static final RenderPassLayout COLOR_DEPTH_STENCIL = RenderPassLayout.simple(
            "AUI color + depth + stencil", GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT_S8_UINT);

    /** In 26.4 render passes own their attachment formats, so derive a matching layout. */
    static RenderPassLayout passLayout(RenderTarget target) {
        GpuTexture color = target.getColorTexture();
        GpuTexture depth = target.hasDepth() ? target.getDepthTexture() : null;
        GpuFormat colorFormat = color != null ? color.getFormat() : GpuFormat.RGBA8_UNORM;
        if (depth == null) {
            if (colorFormat == GpuFormat.RGBA8_UNORM) return RenderPassLayouts.COLOR_ONLY;
            return RenderPassLayout.simple("AUI color", colorFormat);
        }
        GpuFormat depthFormat = depth.getFormat();
        if (colorFormat == GpuFormat.RGBA8_UNORM) {
            if (depthFormat == GpuFormat.D32_FLOAT) return RenderPassLayouts.COLOR_DEPTH;
            if (depthFormat == GpuFormat.D32_FLOAT_S8_UINT) return COLOR_DEPTH_STENCIL;
        }
        return RenderPassLayout.simple("AUI color + depth", colorFormat, depthFormat);
    }

    @Override
    public void setImagePixel(Object nativeImage, int x, int y, int pixel) {
        ((NativeImage) nativeImage).setPixelABGR(x, y, pixel);
    }

    @Override
    public void writeImagePixels(Object nativeImage, int x, int y, int width, int height, int[] abgrPixels) {
        NativeImage image = (NativeImage) nativeImage;
        int index = 0;
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                image.setPixelABGR(x + col, y + row, abgrPixels[index++]);
            }
        }
    }

    /**
     * Queued image quads plus the render type that supplies pipeline, transforms and
     * sampler at flush time. Only one batch is open at a time: {@code
     * TextureRenderQueue} flushes each batch before opening the next.
     */
    private record TextureBatch(BufferBuilder builder, RenderType renderType) {
    }

    private record MeshHandle(BufferBuilder builder, VertexFormat format) {
    }

    private final class PipelineFilterState implements RenderStateScope {
        private final boolean previousDepthTest = depthTest;
        private final int previousDepthFunc = depthFunc;
        private final boolean previousDepthMask = depthMask;
        private final boolean previousBlend = blend;
        private final int previousSrcRgb = srcRgb;
        private final int previousDstRgb = dstRgb;
        private final int previousSrcAlpha = srcAlpha;
        private final int previousDstAlpha = dstAlpha;
        private final boolean previousCull = cull;
        private final RenderPipeline previousShader = currentShader;
        private final GpuTextureView previousSampler0 = samplers[0];
        private final GpuTextureView previousSampler1 = samplers[1];
        private final float previousBlendMode = blendMode;
        private boolean closed;

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            depthTest = previousDepthTest;
            depthFunc = previousDepthFunc;
            depthMask = previousDepthMask;
            blend = previousBlend;
            srcRgb = previousSrcRgb;
            dstRgb = previousDstRgb;
            srcAlpha = previousSrcAlpha;
            dstAlpha = previousDstAlpha;
            cull = previousCull;
            currentShader = previousShader;
            samplers[0] = previousSampler0;
            samplers[1] = previousSampler1;
            blendMode = previousBlendMode;
        }
    }
}
