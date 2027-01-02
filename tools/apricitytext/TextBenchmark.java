package com.sighs.apricityui.layout;

import com.sighs.apricityui.dom.TextNode;
import com.sighs.apricityui.element.TextArea;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.style.Text;
import com.sighs.apricityui.webapi.TestDocumentFactory;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntToDoubleFunction;

/** Same inputs and batch sizes as the snow baseline in docs/text-engine-design.md §9. */
public class TextBenchmark {
    private static final int WARMUP = 12;
    private static final int BATCHES = 25;
    private static final String PHRASE = "Apricity text 0123456789 ";
    private static final String STYLE = "width:320px;height:120px;padding:0;border:0;"
            + "font-family:Consolas;font-size:16px;line-height:20px;font-weight:400;";
    private static final com.sun.management.ThreadMXBean MEMORY =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static volatile double sink;

    private static void measure(String name, int count, Runnable setup, IntToDoubleFunction action) {
        double[] micros = new double[BATCHES];
        double[] bytes = new double[BATCHES];
        long queries = 0;
        long misses = 0;
        for (int k = -WARMUP; k < BATCHES; k++) {
            setup.run();
            Text.queries = Text.misses = 0;
            long allocated = MEMORY.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            double sum = 0;
            for (int i = 0; i < count; i++) sum += action.applyAsDouble(i);
            long elapsed = System.nanoTime() - start;
            long delta = MEMORY.getCurrentThreadAllocatedBytes() - allocated;
            sink = sum;
            if (!Double.isFinite(sum) || sum <= 0) throw new AssertionError(name + " " + sum);
            if (k == -WARMUP) {
                System.out.printf("%s first batch requests=%d misses=%d%n", name, Text.queries, Text.misses);
            }
            if (k < 0) continue;
            micros[k] = elapsed / (1000d * count);
            bytes[k] = delta / (double) count;
            queries += Text.queries;
            misses += Text.misses;
        }
        Arrays.sort(micros);
        Arrays.sort(bytes);
        double operations = (double) BATCHES * count;
        System.out.printf(Locale.ROOT, "%s P50=%.3fus P95=%.3fus bytes=%.1f requests=%.4f misses=%.4f check=%.1f%n",
                name, micros[BATCHES / 2], micros[23], bytes[BATCHES / 2], queries / operations, misses / operations, sink);
    }

    public static void main(String[] args) {
        System.out.println("Font " + new java.awt.Font("Consolas", 0, 16).getPSName());
        for (int repeat : new int[]{1, 160}) {
            Text text = new Text();
            text.fontSize = 16;
            text.fontFamily = "Consolas";
            text.fontWeight = 400;
            text.lineHeight = 20;
            text.content = PHRASE.repeat(repeat);
            measure("wrap" + repeat, repeat == 1 ? 20000 : 128, () -> {},
                    i -> Text.wrap(text, (i & 1) == 0 ? 320 : 300).lines().size());
        }
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "width:800px;height:600px;");
        Element paragraph = new Element(document, "div");
        paragraph.setAttribute("style", STYLE);
        document.body.appendChild(paragraph);
        for (int i = 0; i < 8; i++) {
            Element span = new Element(document, "span");
            span.setAttribute("style", "display:inline;color:" + ((i & 1) == 0 ? "red" : "blue") + ";");
            span.appendChild(new TextNode(document, PHRASE));
            paragraph.appendChild(span);
        }
        TextNode tail = new TextNode(document, "B");
        paragraph.appendChild(tail);
        TextFlowGeometry.of(paragraph);
        measure("rich", 128, () -> {}, i -> {
            tail.setData((i & 1) == 0 ? "A" : "B");
            var lines = TextFlowGeometry.measure(paragraph).lines();
            if (!lines.get(lines.size() - 1).content().equals(tail.getData())) throw new AssertionError();
            return lines.size();
        });
        TextArea area = new TextArea(document);
        area.setAttribute("maxlength", "4096");
        area.setAttribute("style", STYLE + "white-space:pre-wrap;");
        document.body.appendChild(area);
        String base = PHRASE.repeat(80);
        Text.of(area);
        measure("input", 64, () -> {
            area.setValue(base);
            area.setSelectionRange(base.length(), base.length());
            area.measureControlScrollContent();
        }, i -> {
            area.insertText("x");
            if (area.getValue().length() != base.length() + i + 1) throw new AssertionError();
            return area.measureControlScrollContent().height();
        });
        measure("reuse", 20000, () -> {}, i -> area.measureControlScrollContent().height());
        document.disposeLifecycle();
    }
}
