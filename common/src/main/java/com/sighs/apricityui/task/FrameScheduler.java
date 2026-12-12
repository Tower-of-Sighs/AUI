package com.sighs.apricityui.task;

import com.sighs.apricityui.media.AudioEngine;
import com.sighs.apricityui.resource.async.audio.AudioAsyncHandler;
import com.sighs.apricityui.ui.ToastManager;
import com.sighs.apricityui.ui.ZoomHudManager;
import com.sighs.apricityui.world.WorldWindow;
import com.sighs.apricityui.resource.async.image.ImageAsyncHandler;
import com.sighs.apricityui.resource.async.style.StyleAsyncHandler;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Window;

/**
 * AUI 的帧调度器。
 * <p>
 * 目的不是去做功能，而是把 tick/render 的生命周期边界固定下来：
 * <ul>
 *     <li>tick（逻辑线程）：输入/DOM commit/异步资源 apply/样式/布局/绘制队列更新</li>
 *     <li>render（渲染线程）：只读稳定的渲染数据并发出 draw call</li>
 * </ul>
 */
public final class FrameScheduler {
    public static void tick() {
        ToastManager.tick();
        ZoomHudManager.tick();
        WorldWindow.tick();
        Window.window.dispatchIntersectionObserverCallbacks();

        // 1) Drain async apply tasks (style/image/audio decode -> apply)
        StyleAsyncHandler.INSTANCE.tickApplyQueue();
        // 跨 tick 攒批的样式发布：队列空闲时也要推进，等不到后续表时按上限发布。
        StyleAsyncHandler.INSTANCE.tickPendingBatches();
        ImageAsyncHandler.INSTANCE.tickApplyQueue();
        AudioAsyncHandler.INSTANCE.tickApplyQueue();
        AudioEngine.tick();

        // 2) Frame-budgeted initialization and UI build tasks.
        FrameTaskScheduler.tick();

        // 3) Document commit / style flush / layout + paint-list updates
        for (Document document : Document.getAll()) {
            if (document == null) continue;
            document.tickFrame();
        }
        Window.window.tickResizeObservers();
    }

    /**
     * render 入口（渲染线程）。
     * <p>
     * 当前主要用于 drain RenderSystem 的 fenced tasks（例如图片纹理上传）。
     * 未来可在此处接入更多“渲染帧级别”的 begin/end 管理。
     */
    public static void renderBegin() {
        // 1.20.1 上没有 executePendingTasks；渲染线程任务通过 recordRenderCall 直接入队即可。
    }
}
