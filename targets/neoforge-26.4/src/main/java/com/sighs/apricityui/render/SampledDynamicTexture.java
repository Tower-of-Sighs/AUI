package com.sighs.apricityui.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Path;

/** AUI-owned GPU texture: 26.4 removed DynamicTexture, so the handle is implemented here. */
public final class SampledDynamicTexture implements TextureHandle {
    private final String name;
    private NativeImage pixels;
    private GpuTexture texture;
    private GpuTextureView textureView;
    private GpuSampler sampler;

    public SampledDynamicTexture(String name, NativeImage image, boolean linear) {
        this.name = name;
        this.pixels = image;
        create(image.getWidth(), image.getHeight());
        upload();
        setLinear(linear);
    }

    public SampledDynamicTexture(String name, int width, int height, boolean linear) {
        this.name = name;
        this.pixels = new NativeImage(width, height, true);
        create(width, height);
        setLinear(linear);
    }

    private void create(int width, int height) {
        texture = RenderSystem.getDevice().createTexture(() -> name, 5, GpuFormat.RGBA8_UNORM, width, height, 1, 1);
        textureView = RenderSystem.getDevice().createTextureView(texture);
    }

    private void upload() {
        if (texture == null) return;
        pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture);
    }

    public GpuTexture getTexture() {
        return texture;
    }

    public GpuTextureView getTextureView() {
        return textureView;
    }

    public GpuSampler getSampler() {
        return sampler;
    }

    public void setLinear(boolean linear) {
        sampler = RenderSystem.getSamplerCache().getClampToEdge(linear ? FilterMode.LINEAR : FilterMode.NEAREST);
    }

    @Override
    public GpuTextureView textureView() {
        return textureView;
    }

    @Override
    public GpuSampler sampler() {
        return sampler;
    }

    public void dump(Identifier identifier, Path directory) {
        if (pixels == null || pixels.isClosed()) return;
        try {
            pixels.writeToFile(directory.resolve(identifier.toDebugFileName() + ".png"));
        } catch (IOException ignored) {
        }
    }

    public void close() {
        if (textureView != null) {
            textureView.close();
            textureView = null;
        }
        if (texture != null) {
            texture.close();
            texture = null;
        }
        if (pixels != null) {
            pixels.close();
            pixels = null;
        }
    }
}
