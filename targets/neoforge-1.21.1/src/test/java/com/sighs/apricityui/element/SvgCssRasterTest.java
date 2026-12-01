package com.sighs.apricityui.element;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.parser.HTML;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SvgCssRasterTest {
    private static Map<String, BiFunction<Document, String, ? extends Element>> registry;
    private static BiFunction<Document, String, ? extends Element> previousSvgFactory;

    @BeforeAll
    @SuppressWarnings("unchecked")
    static void registerSvg() throws ReflectiveOperationException {
        // Headless tests do not run the loader's @ElementRegister scan.
        var field = Element.class.getDeclaredField("REGISTRY");
        field.setAccessible(true);
        registry = (Map<String, BiFunction<Document, String, ? extends Element>>) field.get(null);
        previousSvgFactory = registry.get(Svg.TAG_NAME);
        Element.register(Svg.TAG_NAME, (document, tag) -> new Svg(document));
    }

    @AfterAll
    static void restoreSvgFactory() {
        if (registry == null) return;
        if (previousSvgFactory == null) registry.remove(Svg.TAG_NAME);
        else registry.put(Svg.TAG_NAME, previousSvgFactory);
    }

    @Test
    void inheritsHtmlPaintAndResolvesCurrentColorOnEachShape() {
        String source = "test://svg-css-inherited-paint";
        HTML.putTemple(source, """
                <html><head><style>
                  .icon { --ink: #ff0000; color: var(--ink); fill: currentColor; stroke: currentColor; stroke-width: 2; }
                  .icon:hover { --ink: #ff00ff; }
                  #outline { fill: none; color: currentColor; }
                  #plain { fill: initial; stroke: initial; }
                  #overridden { fill: #ffff00; }
                </style></head><body>
                  <div class="icon">
                    <svg id="image" width="40" height="10" viewBox="0 0 40 10">
                      <rect x="2" y="2" width="6" height="6" />
                      <g id="group" color="#0000ff">
                        <rect id="outline" x="12" y="2" width="6" height="6" />
                      </g>
                      <rect id="plain" x="22" y="2" width="6" height="6" fill="#ffffff" />
                      <rect id="overridden" x="32" y="2" width="6" height="6" fill="#ffffff" />
                    </svg>
                  </div>
                </body></html>
                """);
        Document document = new Document(source, false);
        try {
            document.refresh();
            Svg svg = (Svg) document.getElementById("image");
            BufferedImage image = rasterize(svg);
            assertEquals(0xffff0000, pixel(image, 5, 5));
            assertEquals(0xff0000ff, pixel(image, 12, 5));
            assertEquals(0, pixel(image, 15, 5));
            assertEquals(0xff000000, pixel(image, 25, 5));
            assertEquals(0, pixel(image, 21.5, 5));
            assertEquals(0xffffff00, pixel(image, 35, 5));

            Element group = document.getElementById("group");
            group.setAttribute("color", "#00ff00");
            document.flushPendingStyleUpdates();
            assertEquals(0xff00ff00, pixel(rasterize(svg), 12, 5));
            group.removeAttribute("color");
            document.flushPendingStyleUpdates();
            assertEquals(0xffff0000, pixel(rasterize(svg), 12, 5));

            document.querySelector(".icon").setHover(true);
            document.flushPendingStyleUpdates();
            assertEquals(0xffff00ff, pixel(rasterize(svg), 5, 5));
            assertEquals(0xffff00ff, pixel(rasterize(svg), 12, 5));
        } finally {
            document.remove();
        }
    }

    @Test
    void rendersHorizontalAndVerticalPathSegments() {
        String source = "test://svg-path-line-segments";
        HTML.putTemple(source, """
                <html><body>
                  <svg id="image" width="20" height="20" viewBox="0 0 20 20">
                    <path d="M 2 5 H 18" fill="none" stroke="#ff0000" stroke-width="2" />
                    <path d="M 5 2 V 18" fill="none" stroke="#0000ff" stroke-width="2" />
                  </svg>
                </body></html>
                """);
        Document document = new Document(source, false);
        try {
            document.refresh();
            Svg svg = (Svg) document.getElementById("image");
            BufferedImage image = rasterize(svg);
            assertEquals(0xffff0000, image.getRGB(image.getWidth() / 2, image.getHeight() / 4));
            assertEquals(0xff0000ff, image.getRGB(image.getWidth() / 4, image.getHeight() / 2));
        } finally {
            document.remove();
        }
    }

    @Test
    void repeatedMovetoPairsKeepTheOriginalSubpathStart() {
        String source = "test://svg-repeated-moveto-pairs";
        HTML.putTemple(source, """
                <html><body>
                  <svg id="image" width="20" height="20" viewBox="0 0 20 20">
                    <path d="M 2 2 18 2 18 18 2 18 Z" fill="#ff0000" stroke="none" />
                  </svg>
                </body></html>
                """);
        Document document = new Document(source, false);
        try {
            document.refresh();
            Svg svg = (Svg) document.getElementById("image");
            assertEquals(0xffff0000, rasterize(svg).getRGB(40, 40));
        } finally {
            document.remove();
        }
    }

    @Test
    void viewBoxMeetsByDefaultAndHonorsNoneAlignment() {
        String source = "test://svg-preserve-aspect-ratio";
        HTML.putTemple(source, """
                <html><body>
                  <svg id="meet" width="40" height="20" viewBox="0 0 20 20">
                    <rect width="20" height="20" fill="#ff0000" />
                  </svg>
                  <svg id="none" width="40" height="20" viewBox="0 0 20 20" preserveAspectRatio="none">
                    <rect width="20" height="20" fill="#0000ff" />
                  </svg>
                </body></html>
                """);
        Document document = new Document(source, false);
        try {
            document.refresh();
            BufferedImage meet = rasterize((Svg) document.getElementById("meet"));
            BufferedImage none = rasterize((Svg) document.getElementById("none"));
            assertEquals(0, meet.getRGB(20, 40) >>> 24);
            assertEquals(0xffff0000, meet.getRGB(40, 40));
            assertEquals(0xff0000ff, none.getRGB(20, 40));
        } finally {
            document.remove();
        }
    }

    @Test
    void appliesGroupTransformsRoundedCornersAndSvgStrokeDashes() {
        String source = "test://svg-transform-rounded-rect-dashes";
        HTML.putTemple(source, """
                <html><head><style>
                  .dash { fill: none; stroke: #0000ff; stroke-width: 2; stroke-dasharray: 4 4; }
                </style></head><body>
                  <svg id="image" width="40" height="20" viewBox="0 0 40 20">
                    <defs><rect x="0" y="0" width="40" height="20" fill="#ffff00" /></defs>
                    <g transform="translate(10 0)">
                      <rect x="0" y="0" width="10" height="10" rx="5" fill="#ff0000" />
                    </g>
                    <g class="dash"><path d="M 0 15 H 40" /></g>
                    <path d="M 0 18 H 40" fill="none" stroke="#00ff00" stroke-width="0" />
                  </svg>
                </body></html>
                """);
        Document document = new Document(source, false);
        try {
            document.refresh();
            BufferedImage image = rasterize((Svg) document.getElementById("image"));
            assertEquals(0, image.getRGB(40, 2) >>> 24, "rounded corner remains transparent");
            assertEquals(0xffff0000, image.getRGB(60, 20));
            assertEquals(0xff0000ff, image.getRGB(8, 60));
            assertEquals(0, image.getRGB(24, 60) >>> 24, "dash gap remains transparent");
            assertEquals(0, image.getRGB(80, 72) >>> 24, "zero-width stroke is not painted");
        } finally {
            document.remove();
        }
    }

    @Test
    void evenOddFillRuleCreatesTheSpecifiedInteriorHole() {
        String source = "test://svg-evenodd-fill-rule";
        HTML.putTemple(source, """
                <html><body>
                  <svg id="image" width="20" height="20" viewBox="0 0 20 20">
                    <path d="M 2 2 H 18 V 18 H 2 Z M 6 6 H 14 V 14 H 6 Z"
                          fill="#ff0000" fill-rule="evenodd" />
                  </svg>
                </body></html>
                """);
        Document document = new Document(source, false);
        try {
            document.refresh();
            BufferedImage image = rasterize((Svg) document.getElementById("image"));
            assertEquals(0xffff0000, image.getRGB(16, 40));
            assertEquals(0, image.getRGB(40, 40) >>> 24);
        } finally {
            document.remove();
        }
    }

    @Test
    void descendantHoverRepaintsTheCachedSurface() {
        String source = "test://svg-css-hover-paint";
        HTML.putTemple(source, """
                <html><head><style>
                  #icon { fill: #ff0000; }
                  #icon:hover { fill: #00ff00; }
                </style></head><body>
                  <svg id="image" width="40" height="10" viewBox="0 0 40 10">
                    <rect id="icon" x="2" y="2" width="6" height="6" />
                  </svg>
                </body></html>
                """);
        Document document = new Document(source, false);
        try {
            document.refresh();
            Svg svg = (Svg) document.getElementById("image");
            assertEquals(0xffff0000, pixel(rasterize(svg), 5, 5));

            Element icon = document.getElementById("icon");
            icon.setHover(true);
            document.flushPendingStyleUpdates();
            assertEquals(0xff00ff00, pixel(rasterize(svg), 5, 5));

            icon.setHover(false);
            document.flushPendingStyleUpdates();
            assertEquals(0xffff0000, pixel(rasterize(svg), 5, 5));
        } finally {
            document.remove();
        }
    }

    private static BufferedImage rasterize(Svg svg) {
        svg.renderVectorSurface();
        return svg.getSurface();
    }

    private static int pixel(BufferedImage image, double x, double y) {
        return image.getRGB((int) (x * image.getWidth() / 40), (int) (y * image.getHeight() / 10));
    }
}
