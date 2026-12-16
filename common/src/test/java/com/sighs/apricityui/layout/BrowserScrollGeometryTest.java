package com.sighs.apricityui.layout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.geometry.Borders;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.Insets;
import com.sighs.apricitylayout.api.style.PositionType;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.scroll.ScrollbarGutter;
import com.sighs.apricitylayout.api.scroll.ScrollbarStyle;
import com.sighs.apricitylayout.api.style.Direction;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.FlexStyle;
import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.parser.HTML;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.List;

import static com.sighs.apricitylayout.api.style.Length.auto;
import static com.sighs.apricitylayout.api.style.Length.px;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class BrowserScrollGeometryTest {
    // Match occupied space. AUI includes track insets, Edge uses the full declared size.
    private static final String EDGE_TRACK = "width:12px;height:8px";
    private static final String AUI_TRACK = "width:9px;height:6px";
    private static final String PAGE = """
            <!doctype html><html><head><style>
            html,body{margin:0;padding:0}
            .panel{box-sizing:content-box;width:120px;height:80px;border:2px solid black;padding:4px 6px;overflow:auto}
            .panel::-webkit-scrollbar{TRACK}
            </style></head><body>
            <div class="panel" id="fit"><div style="height:24px"></div></div>
            <div class="panel" id="tall"><div style="height:140px"></div></div>
            <div class="panel" id="wide"><div style="width:170px;height:24px"></div></div>
            <div class="panel" id="vertical-first"><div style="width:118px;height:140px"></div></div>
            <div class="panel" id="horizontal-first"><div style="width:170px;height:78px"></div></div>
            <div class="panel" id="forced" style="overflow:scroll"><div style="height:24px"></div></div>
            <div class="panel" id="stable" style="scrollbar-gutter:stable"><div style="height:24px"></div></div>
            <div class="panel" id="mirror" style="scrollbar-gutter:stable both-edges"><div style="height:24px"></div></div>
            <div class="panel" id="rtl" style="direction:rtl"><div style="height:140px"></div></div>
            <div class="panel" id="hidden" style="overflow:hidden"><div style="width:170px;height:140px"></div></div>
            <div class="panel" id="clip" style="overflow:clip"><div style="width:170px;height:140px"></div></div>
            <div class="panel" id="visible" style="overflow:visible"><div style="width:170px;height:140px"></div></div>
            <div class="panel" id="mixed" style="overflow:clip auto"><div style="width:170px;height:140px"></div></div>
            <div class="panel" id="absolute" style="position:relative"><div style="position:absolute;left:6px;top:4px;width:170px;height:140px"></div></div>
            <div class="panel" id="nested"><div style="width:25px;height:20px"><div style="width:170px;height:140px"></div></div></div>
            <div class="panel" id="margin"><div style="width:170px;height:140px;margin-right:10px;margin-bottom:12px"></div></div>
            <div class="panel" id="negative"><div style="width:170px;height:140px;margin-right:-10px;margin-bottom:-12px"></div></div>
            <div class="panel" id="no-track" style="scrollbar-width:none"><div style="width:170px;height:140px"></div></div>
            <div class="panel" id="grid" style="display:grid;grid-template-columns:1fr"><div style="height:140px"></div></div>
            <div class="panel" id="flex" style="display:flex;flex-direction:column"><div style="height:140px;flex-shrink:0"></div></div>
            </body></html>
            """;

    // Child input width (0 denotes auto) and height, followed by the Edge snapshot.
    // Values are client w/h, scroll w/h, max scroll x/y, child x/y relative to the border, child w/h.
    private record Sample(String id, int width, int height, double... expected) {}
    private static final List<Sample> SAMPLES = List.of(
            new Sample("fit", 0, 24,                132, 88, 132, 88, 0, 0, 8, 6, 120, 24),
            new Sample("tall", 0, 140,              120, 88, 120, 148, 0, 60, 8, 6, 108, 140),
            new Sample("wide", 170, 24,             132, 80, 182, 80, 50, 0, 8, 6, 170, 24),
            new Sample("vertical-first", 118, 140,  120, 80, 130, 148, 10, 68, 8, 6, 118, 140),
            new Sample("horizontal-first", 170, 78, 120, 80, 182, 86, 62, 6, 8, 6, 170, 78),
            new Sample("forced", 0, 24,             120, 80, 120, 80, 0, 0, 8, 6, 108, 24),
            new Sample("stable", 0, 24,             120, 88, 120, 88, 0, 0, 8, 6, 108, 24),
            new Sample("mirror", 0, 24,             108, 88, 108, 88, 0, 0, 20, 6, 96, 24),
            new Sample("rtl", 0, 140,               120, 88, 120, 148, 0, 60, 20, 6, 108, 140),
            new Sample("hidden", 170, 140,          132, 88, 182, 148, 50, 60, 8, 6, 170, 140),
            new Sample("clip", 170, 140,            132, 88, 176, 144, 0, 0, 8, 6, 170, 140),
            new Sample("visible", 170, 140,         132, 88, 176, 144, 0, 0, 8, 6, 170, 140),
            new Sample("mixed", 170, 140,           120, 88, 182, 148, 62, 60, 8, 6, 170, 140),
            new Sample("absolute", 170, 140,        120, 80, 176, 144, 56, 64, 8, 6, 170, 140),
            new Sample("nested", 25, 20,            120, 80, 176, 144, 56, 64, 8, 6, 25, 20),
            new Sample("margin", 170, 140,          120, 80, 192, 160, 72, 80, 8, 6, 170, 140),
            new Sample("negative", 170, 140,        120, 80, 176, 144, 56, 64, 8, 6, 170, 140),
            new Sample("no-track", 170, 140,        132, 88, 182, 148, 50, 60, 8, 6, 170, 140),
            new Sample("grid", 0, 140,              120, 88, 120, 148, 0, 60, 8, 6, 108, 140),
            new Sample("flex", 0, 140,              120, 88, 120, 148, 0, 60, 8, 6, 108, 140));

    @Test void auiMatchesEdge() {
        String path = "test://scroll-geometry/edge";
        HTML.putTemple(path, PAGE.replace("TRACK", AUI_TRACK));
        Document document = new Document(path, false);
        try {
            document.refresh();
            document.tickFrame();
            assertAll(SAMPLES.stream().<Executable>map(sample -> () -> {
                var panel = document.getElementById(sample.id);
                var border = panel.getBoundingClientRect();
                var child = panel.children.get(0).getBoundingClientRect();
                var scroll = AuiLayoutBridge.tree(panel).getScrollMetrics(AuiLayoutBridge.node(panel));
                assertArrayEquals(sample.expected, new double[]{panel.getClientWidth(), panel.getClientHeight(),
                        panel.scrollWidth, panel.scrollHeight, scroll.maxScrollLeft(), scroll.maxScrollTop(),
                        child.x - border.x, child.y - border.y, child.width, child.height}, 0.01, sample.id);
            }));
        } finally {
            document.remove();
        }
    }

    @Test void standaloneMatchesEdge() {
        assertAll(SAMPLES.stream().<Executable>map(sample -> () -> {
            LayoutTree<String> tree = new LayoutTree<>();
            var root = tree.createNode("root");
            var panel = tree.createNode(sample.id);
            var child = tree.createNode("child");
            tree.setStyle(panel, panelStyle(sample.id));
            var item = LayoutStyle.builder().width(sample.width == 0 ? auto() : px(sample.width)).height(px(sample.height));
            if (sample.id.equals("flex")) item.flex(FlexStyle.builder().shrink(0).build());
            if (sample.id.equals("absolute")) item.position(PositionType.ABSOLUTE).inset(new Insets(px(4), auto(), auto(), px(6)));
            if (sample.id.equals("margin") || sample.id.equals("negative")) {
                int sign = sample.id.equals("negative") ? -1 : 1;
                item.margin(new Edges(px(0), px(10 * sign), px(12 * sign), px(0)));
            }
            if (sample.id.equals("nested")) {
                var extra = tree.createNode("grandchild");
                tree.setStyle(extra, LayoutStyle.builder().width(px(170)).height(px(140)).build());
                tree.appendChild(child, extra);
            }
            tree.setStyle(child, item.build());
            tree.appendChild(root, panel);
            tree.appendChild(panel, child);
            tree.compute(root, LayoutConstraints.exact(640, 480), LayoutEnvironment.of(640, 480));
            var border = tree.getLayout(panel).borderBox();
            var client = tree.getLayout(panel).clientBox();
            var rect = tree.getLayout(child).borderBox();
            var scroll = tree.getScrollMetrics(panel);
            assertArrayEquals(sample.expected, new double[]{client.width(), client.height(),
                    scroll.content().width(), scroll.content().height(), scroll.maxScrollLeft(), scroll.maxScrollTop(),
                    rect.x() - border.x(), rect.y() - border.y(), rect.width(), rect.height()}, 0.01, sample.id);
        }));
    }

    private static LayoutStyle panelStyle(String id) {
        var overflow = switch (id) {
            case "forced" -> Overflow.SCROLL;
            case "hidden" -> Overflow.HIDDEN;
            case "clip" -> Overflow.CLIP;
            case "visible" -> Overflow.VISIBLE;
            default -> Overflow.AUTO;
        };
        var gutter = switch (id) {
            case "stable" -> ScrollbarGutter.STABLE;
            case "mirror" -> ScrollbarGutter.STABLE_BOTH_EDGES;
            default -> ScrollbarGutter.AUTO;
        };
        var style = LayoutStyle.builder().width(px(120)).height(px(80)).border(new Borders(Edges.all(px(2))))
                .padding(Edges.verticalHorizontal(px(4), px(6))).overflowX(overflow).overflowY(overflow)
                .scrollbar(id.equals("no-track") ? ScrollbarStyle.OVERLAY : new ScrollbarStyle(gutter, 8, 12));
        switch (id) {
            case "rtl" -> style.direction(Direction.RTL);
            case "mixed" -> style.overflowX(Overflow.CLIP);
            case "absolute" -> style.position(PositionType.RELATIVE);
            case "grid" -> style.display(Display.GRID).template(GridTemplate.builder()
                    .columns(GridTemplate.AxisTemplate.tracks(GridTemplate.GridTrack.fr(1))).build());
            case "flex" -> style.display(Display.FLEX).flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build());
        }
        return style.build();
    }
}
