package com.sighs.apricityui.neoforge;

import com.sighs.apricityui.render.FilterRenderer;
import com.sighs.apricityui.render.OutputTargets;
import com.sighs.apricityui.spi.AuiRenderService;
import com.sighs.apricityui.spi.AuiServices;
import org.junit.jupiter.api.Test;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that NeoForge 26.4 keeps the main render target at D32_FLOAT for
 * vanilla RenderPassLayouts.COLOR_DEPTH compatibility while AUI's own PIP and
 * offscreen targets still use D32_FLOAT_S8_UINT stencil masks.
 *
 * <p>MC/NeoForge types are provided at test runtime only, so they are accessed
 * through reflection (mirroring PipelineAdaptationTest and FeatureRenderBridgeTest).</p>
 */
class MainTargetStencilCompatibilityTest {
    private static final String GPU_FORMAT = "com.mojang.renderpearl.api.GpuFormat";
    private static final String GPU_TEXTURE = "com.mojang.renderpearl.api.textures.GpuTexture";
    private static final String GPU_TEXTURE_VIEW = "com.mojang.renderpearl.api.textures.GpuTextureView";
    private static final String RENDER_TARGET = "com.mojang.blaze3d.pipeline.RenderTarget";
    private static final String RENDER_PASS_LAYOUTS = "net.minecraft.client.renderer.RenderPassLayouts";
    private static final String RENDER_PASS_DESCRIPTOR = "com.mojang.renderpearl.api.commands.RenderPassDescriptor";
    private static final String CONFIGURE_MAIN_TARGET_EVENT =
            "net.neoforged.neoforge.client.event.ConfigureMainRenderTargetEvent";
    private static final String PIPELINE_PKG = "com.mojang.renderpearl.api.pipeline.";
    private static final String RENDER_PIPELINE = "com.mojang.blaze3d.pipeline.RenderPipeline";
    private static final int GL_EQUAL = 0x0202;
    private static final int GL_KEEP = 0x1E00;

    private static volatile Class<?> stubTargetClass;

    @Test
    void bootstrapDoesNotRequestMainRenderTargetStencil() throws Exception {
        Class<?> eventType = Class.forName(CONFIGURE_MAIN_TARGET_EVENT);
        for (Method method : ClientServicesBootstrap.class.getDeclaredMethods()) {
            for (Class<?> parameter : method.getParameterTypes()) {
                assertFalse(eventType.isAssignableFrom(parameter),
                        "ClientServicesBootstrap must not listen to ConfigureMainRenderTargetEvent: " + method);
            }
        }
        Object event = eventType.getConstructor().newInstance();
        assertEquals(false, call(event, "isStencilEnabled"));
    }

    @Test
    void levelMainPassLayoutAcceptsD32FloatAndRejectsD32FloatS8Uint() throws Exception {
        Object colorDepth = field(RENDER_PASS_LAYOUTS, "COLOR_DEPTH");
        Object rgba8 = field(GPU_FORMAT, "RGBA8_UNORM");
        Object d32 = field(GPU_FORMAT, "D32_FLOAT");
        Object d32s8 = field(GPU_FORMAT, "D32_FLOAT_S8_UINT");

        Object colorView = textureView(texture(rgba8, 1280, 720));
        Object d32View = textureView(texture(d32, 1280, 720));
        Object d32s8View = textureView(texture(d32s8, 1280, 720));

        // Reproduces issue #184: LevelRenderer.addMainPass passes COLOR_DEPTH (D32_FLOAT)
        // with a stencilled MainTarget attachment (D32_FLOAT_S8_UINT).
        Object mismatchBuilder = descriptorBuilder("Level Main", colorDepth);
        call(mismatchBuilder, "withAttachment", colorView);
        InvocationTargetException mismatch = assertThrows(InvocationTargetException.class,
                () -> call(mismatchBuilder, "withAttachment", d32s8View));
        assertTrue(mismatch.getCause() instanceof IllegalArgumentException);
        String message = mismatch.getCause().getMessage();
        assertTrue(message.contains("D32_FLOAT_S8_UINT") && message.contains("D32_FLOAT"), message);

        // Main target kept at D32_FLOAT matches COLOR_DEPTH cleanly.
        Object okBuilder = descriptorBuilder("Level Main", colorDepth);
        call(okBuilder, "withAttachment", colorView);
        call(okBuilder, "withAttachment", d32View);
        assertNotNull(call(okBuilder, "build"));
    }

    @Test
    void stencilRemainsAvailableOnAuiTargetsWhileMainTargetUsesD32Float() throws Exception {
        Object rgba8 = field(GPU_FORMAT, "RGBA8_UNORM");
        Object d32 = field(GPU_FORMAT, "D32_FLOAT");
        Object d32s8 = field(GPU_FORMAT, "D32_FLOAT_S8_UINT");
        Object d24s8 = field(GPU_FORMAT, "D24_UNORM_S8_UINT");
        Object colorDepth = field(RENDER_PASS_LAYOUTS, "COLOR_DEPTH");
        Object colorOnly = field(RENDER_PASS_LAYOUTS, "COLOR_ONLY");

        Object mainTarget = stubRenderTarget("Main", rgba8, d32, 1280, 720);
        Object pipTarget = stubRenderTarget("apricityui_pip", rgba8, d32s8, 1280, 720);
        Object reducedStencilTarget = stubRenderTarget("reduced_stencil", rgba8, d24s8, 640, 360);
        Object colorOnlyTarget = stubRenderTarget("apricityui_backdrop", rgba8, null, 640, 360);
        Object sourcePipeline = samplePipeline();

        Object previousTarget = explicitTarget();
        AuiRenderService previousRender = AuiServices.render();
        try {
            AuiServices.setRender(RenderService.INSTANCE);
            // Even with a D32_FLOAT main target active and no OpenGL context (as on Vulkan),
            // querying stencil capability must succeed safely without native GL aborts and
            // never latch stencil masks off for AUI's own PIP/filter targets.
            setCurrentTarget(mainTarget);
            assertNull(RenderService.INSTANCE.getGLVersionString());
            assertTrue(RenderService.INSTANCE.supportsStencil());
            assertTrue(FilterRenderer.isStencilAvailable());
            assertFalse(RenderService.INSTANCE.currentTargetHasStencil());

            Object mainLayout = passLayout(mainTarget);
            assertEquals(colorDepth, mainLayout);
            assertEquals(List.of(rgba8, d32), call(mainLayout, "attachmentFormats"));
            Object mainPassBuilder = descriptorBuilder("AUI world", mainLayout);
            call(mainPassBuilder, "withAttachment", call(mainTarget, "getColorTextureView"));
            call(mainPassBuilder, "withAttachment", call(mainTarget, "getDepthTextureView"));
            assertNotNull(call(mainPassBuilder, "build"));

            // Active stencil state is stripped on depth-only main target draws (e.g. WorldWindow).
            RenderService.INSTANCE.enableStencilTest();
            RenderService.INSTANCE.setStencilFunc(GL_EQUAL, 1, 0xFF);
            RenderService.INSTANCE.setStencilMask(0x00);
            RenderService.INSTANCE.setStencilOp(GL_KEEP, GL_KEEP, GL_KEEP);
            Object mainAdapted = adaptPipeline(sourcePipeline, false);
            Object mainDepthState = call(mainAdapted, "getDepthStencilState");
            assertNotNull(mainDepthState);
            assertNull(call(mainDepthState, "stencilTest"));

            // On AUI's own D32_FLOAT_S8_UINT PIP/offscreen target, stencil masks and pass layout match.
            setCurrentTarget(pipTarget);
            assertTrue(RenderService.INSTANCE.supportsStencil());
            assertTrue(FilterRenderer.isStencilAvailable());
            assertTrue(RenderService.INSTANCE.currentTargetHasStencil());

            Object pipLayout = passLayout(pipTarget);
            assertEquals(List.of(rgba8, d32s8), call(pipLayout, "attachmentFormats"));
            Object pipPassBuilder = descriptorBuilder("AUI pip", pipLayout);
            call(pipPassBuilder, "withAttachment", call(pipTarget, "getColorTextureView"));
            call(pipPassBuilder, "withAttachment", call(pipTarget, "getDepthTextureView"));
            assertNotNull(call(pipPassBuilder, "build"));

            Object pipAdapted = adaptPipeline(sourcePipeline, false);
            Object pipDepthState = call(pipAdapted, "getDepthStencilState");
            assertNotNull(pipDepthState);
            assertNotNull(call(pipDepthState, "stencilTest"));

            // Reduced 24+8 depth-stencil targets also produce a matching layout and report stencil.
            setCurrentTarget(reducedStencilTarget);
            assertTrue(RenderService.INSTANCE.currentTargetHasStencil());
            Object reducedLayout = passLayout(reducedStencilTarget);
            assertEquals(List.of(rgba8, d24s8), call(reducedLayout, "attachmentFormats"));
            Object reducedBuilder = descriptorBuilder("AUI d24s8", reducedLayout);
            call(reducedBuilder, "withAttachment", call(reducedStencilTarget, "getColorTextureView"));
            call(reducedBuilder, "withAttachment", call(reducedStencilTarget, "getDepthTextureView"));
            assertNotNull(call(reducedBuilder, "build"));

            // Color-only scratch targets keep COLOR_ONLY layout and report no stencil.
            setCurrentTarget(colorOnlyTarget);
            assertFalse(RenderService.INSTANCE.currentTargetHasStencil());
            Object backdropLayout = passLayout(colorOnlyTarget);
            assertEquals(colorOnly, backdropLayout);
            Object backdropBuilder = descriptorBuilder("AUI backdrop", backdropLayout);
            call(backdropBuilder, "withAttachment", call(colorOnlyTarget, "getColorTextureView"));
            assertNotNull(call(backdropBuilder, "build"));
        } finally {
            RenderService.INSTANCE.disableStencilTest();
            setCurrentTarget(previousTarget);
            AuiServices.setRender(previousRender);
        }
    }

    private static Object descriptorBuilder(String label, Object layout) throws Exception {
        Class<?> descriptor = Class.forName(RENDER_PASS_DESCRIPTOR);
        Class<?> layoutType = Class.forName("com.mojang.renderpearl.api.pipeline.RenderPassLayout");
        Method factory = descriptor.getMethod("builder", Supplier.class, layoutType);
        return factory.invoke(null, (Supplier<String>) () -> label, layout);
    }

    private static Object passLayout(Object renderTarget) throws Exception {
        Class<?> rt = Class.forName(RENDER_TARGET);
        Method method = RenderService.class.getDeclaredMethod("passLayout", rt);
        return method.invoke(null, renderTarget);
    }

    private static Object explicitTarget() throws Exception {
        return OutputTargets.class.getMethod("explicitTarget").invoke(null);
    }

    private static void setCurrentTarget(Object renderTarget) throws Exception {
        Class<?> rt = Class.forName(RENDER_TARGET);
        OutputTargets.class.getMethod("setCurrent", rt).invoke(null, renderTarget);
    }

    private static Object adaptPipeline(Object source, boolean vanillaReverseDepth) throws Exception {
        Class<?> pipelineType = Class.forName(RENDER_PIPELINE);
        Method method = RenderService.class.getMethod("adaptPipeline", pipelineType, boolean.class);
        return method.invoke(RenderService.INSTANCE, source, vanillaReverseDepth);
    }

    private static Object samplePipeline() throws Exception {
        Class<?> pipeline = Class.forName(RENDER_PIPELINE);
        Object snippets = Array.newInstance(Class.forName(RENDER_PIPELINE + "$Snippet"), 0);
        Object builder = call(pipeline, "builder", snippets);
        call(builder, "withLocation", "apricityui/test_stencil_compat");
        call(builder, "withVertexShader", "core/gui");
        call(builder, "withFragmentShader", "core/gui");
        call(builder, "withBindGroupLayout", field("net.minecraft.client.renderer.BindGroupLayouts", "PROJECTION"));
        call(builder, "withVertexBinding", 0, field("com.mojang.blaze3d.vertex.DefaultVertexFormat", "POSITION_COLOR"));
        call(builder, "withPrimitiveTopology", field(PIPELINE_PKG + "PrimitiveTopology", "QUADS"));
        Object color = Class.forName(PIPELINE_PKG + "ColorTargetState")
                .getConstructor(Optional.class, int.class)
                .newInstance(Optional.empty(), 0xF);
        call(builder, "withColorTargetState", color);
        Object depth = Class.forName(PIPELINE_PKG + "DepthStencilState")
                .getConstructor(Class.forName(PIPELINE_PKG + "CompareOp"), boolean.class, float.class, float.class)
                .newInstance(field(PIPELINE_PKG + "CompareOp", "LESS_THAN_OR_EQUAL"), true, 0f, 0f);
        call(builder, "withDepthStencilState", depth);
        return call(builder, "build");
    }

    private static Object texture(Object format, int width, int height) throws Exception {
        Class<?> type = Class.forName(GPU_TEXTURE);
        return Proxy.newProxyInstance(MainTargetStencilCompatibilityTest.class.getClassLoader(),
                new Class<?>[] { type },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getFormat" -> format;
                    case "getWidth" -> width;
                    case "getHeight" -> height;
                    case "usage" -> 15;
                    case "isClosed" -> false;
                    case "toString" -> "StubTexture[" + format + " " + width + "x" + height + "]";
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static Object textureView(Object texture) throws Exception {
        Class<?> type = Class.forName(GPU_TEXTURE_VIEW);
        int width = (int) call(texture, "getWidth", 0);
        int height = (int) call(texture, "getHeight", 0);
        return Proxy.newProxyInstance(MainTargetStencilCompatibilityTest.class.getClassLoader(),
                new Class<?>[] { type },
                (proxy, method, args) -> switch (method.getName()) {
                    case "texture" -> texture;
                    case "getWidth" -> width;
                    case "getHeight" -> height;
                    case "isClosed" -> false;
                    case "toString" -> "StubTextureView[" + texture + "]";
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static Object stubRenderTarget(String label, Object colorFormat, Object depthFormat,
                                           int width, int height) throws Exception {
        Object colorTex = colorFormat == null ? null : texture(colorFormat, width, height);
        Object colorView = colorTex == null ? null : textureView(colorTex);
        Object depthTex = depthFormat == null ? null : texture(depthFormat, width, height);
        Object depthView = depthTex == null ? null : textureView(depthTex);

        Class<?> stub = ensureStubTargetClass();
        return stub.getConstructors()[0].newInstance(
                label, colorFormat, depthFormat, colorTex, colorView, depthTex, depthView, width, height);
    }

    private static Class<?> ensureStubTargetClass() throws Exception {
        Class<?> existing = stubTargetClass;
        if (existing != null) return existing;

        ClassDesc self = ClassDesc.of("com.sighs.apricityui.neoforge", "StubRenderTargetForTest");
        ClassDesc superDesc = ClassDesc.of(RENDER_TARGET);
        ClassDesc formatDesc = ClassDesc.of(GPU_FORMAT);
        ClassDesc texDesc = ClassDesc.of(GPU_TEXTURE);
        ClassDesc viewDesc = ClassDesc.of(GPU_TEXTURE_VIEW);
        MethodTypeDesc ctorType = MethodTypeDesc.of(ConstantDescs.CD_void,
                ConstantDescs.CD_String, formatDesc, formatDesc, texDesc, viewDesc, texDesc, viewDesc,
                ConstantDescs.CD_int, ConstantDescs.CD_int);
        MethodTypeDesc superCtor = MethodTypeDesc.of(ConstantDescs.CD_void,
                ConstantDescs.CD_String, formatDesc, formatDesc);

        byte[] bytes = ClassFile.of().build(self, cb -> cb
                .withSuperclass(superDesc)
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(ConstantDescs.INIT_NAME, ctorType, ClassFile.ACC_PUBLIC, code -> code
                        .aload(0)
                        .aload(1)
                        .aload(2)
                        .aload(3)
                        .invokespecial(superDesc, ConstantDescs.INIT_NAME, superCtor)
                        .aload(0).aload(4).putfield(superDesc, "colorTexture", texDesc)
                        .aload(0).aload(5).putfield(superDesc, "colorTextureView", viewDesc)
                        .aload(0).aload(6).putfield(superDesc, "depthTexture", texDesc)
                        .aload(0).aload(7).putfield(superDesc, "depthTextureView", viewDesc)
                        .aload(0).iload(8).putfield(superDesc, "width", ConstantDescs.CD_int)
                        .aload(0).iload(9).putfield(superDesc, "height", ConstantDescs.CD_int)
                        .return_()));

        Class<?> defined = MethodHandles.lookup().defineClass(bytes);
        stubTargetClass = defined;
        return defined;
    }

    private static Object field(String type, String name) throws Exception {
        return Class.forName(type).getField(name).get(null);
    }

    private static Object call(Object receiver, String name, Object... args) throws Exception {
        Class<?> type = receiver instanceof Class<?> clazz ? clazz : receiver.getClass();
        for (Method method : type.getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
            Class<?>[] parameters = method.getParameterTypes();
            boolean matches = true;
            for (int i = 0; i < args.length; i++) {
                Class<?> parameter = parameters[i];
                if (parameter == int.class) parameter = Integer.class;
                if (parameter == boolean.class) parameter = Boolean.class;
                if (parameter == float.class) parameter = Float.class;
                if (args[i] != null && !parameter.isInstance(args[i])) matches = false;
            }
            if (matches) return method.invoke(receiver instanceof Class<?> ? null : receiver, args);
        }
        throw new NoSuchMethodException(type + "." + name);
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        if (type == long.class) return 0L;
        return null;
    }
}
