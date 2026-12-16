# HTML / CSS Coverage

AUI is a self-built HTML/CSS engine, not an embedded browser. This page answers one question: **which web idioms can be carried over directly, and which will be silently degraded or ignored**.

Three support tiers:

| Mark | Meaning |
| --- | --- |
| ✅ | Behavior is essentially the same as a browser |
| 🟡 | Partial support: parses and behaves, but with clear gaps versus the spec |
| ❌ | Unsupported: ignored when set (CSS properties warn once) |

Overall profile: the selector layer is the most complete; layout is a "common subset + key omissions" (for example, complex table layout has limitations); the painting layer covers a lot (shadows, filters, clip-path, transforms, animations all work); the HTML layer targets UI rather than documents — **there is no UA default styling**, so `h1` and `div` are visually indistinguishable.

## Migration Cheat Sheet

If you're short on time, read only this section. Before moving a browser page into AUI, check in priority order:

1. **UA styles are zero**: write all styles for h1-h6, p, ul/li yourself; don't use br/hr to express layout;
2. **Layout to avoid**: complex negative-margin combinations and complex table layout;
3. **Value parsing to avoid**: calc multiplication/division, border/outline styles like dashed (solid only), currentColor, named colors beyond the 26, radial/conic gradients, skew/matrix transforms;
4. **Cascade caveat**: the cascade follows browser ordering — normal inline > normal stylesheet, stylesheet `!important` > normal inline, inline `!important` wins over everything;
5. **Text caveats**: italic has no effect (use oblique), justify has no effect, vertical-align only works with baseline, text-decoration only has underline/line-through;
6. **Form caveats**: types like date/email/url degrade to plain text boxes; form submission only fires an event, no request;
7. **transition whitelist**: properties outside the list (font-size, etc.) jump instantly; numeric Grid tracks and gaps transition, while structural changes jump.

## HTML Parser

A regex-based tokenizer, not a standard tree builder.

- ✅ All attribute syntaxes, comments, doctype stripping, self-closing and void tags, script/style raw text, always synthesizing html/head/body;
- 🟡 Only six named entities — `amp apos gt lt nbsp quot` — plus numeric entities; there is pop-stack error recovery, but **no browser-style implicit tag generation** — `<p>` is not auto-closed, `<tbody>` is not inserted;
- 🟡 A `<script>` with both src and inline content executes **both** (non-standard); no defer/async/module;
- `<head>` children (title, etc.) don't enter the DOM; there is no `document.title`; `<meta>` only reads the four aui-* specific configs aui-viewport, aui-mouse-events, aui-hyphen-break, and aui-preload (see the [meta section](apricity-screen#page-meta-configuration)); charset is fixed to UTF-8.

## HTML Elements

**Tags with dedicated implementations**: html/head/body, div/span, pre, textarea (multi-line editing + drag resize), select/option/optgroup (popup layer + full keyboard operation), canvas (2d only), img (async loading, load/error; **no alt rendering, no srcset**), audio (HTMLAudioElement semantics, OGG/WAV, self-drawn controls bar; **no video, no MP3**), a (click only opens href in the system browser), svg/path (subset).

**input, tiered by type**:

| type | Support |
| --- | --- |
| text (including unrecognized fallback) | ✅ Editing, selection, placeholder, maxlength, undo |
| number / range | ✅ Spinner, slider track, min/max/step |
| checkbox / radio | ✅ Custom-drawn controls, group mutual exclusion |
| color | ✅ Framework ColorPicker |
| password | 🟡 Only replaces rendering with `*` |
| file | 🟡 System file dialog, but you only get a path string |
| button / submit / reset / image | 🟡 Unified button mode; image does not display a picture |
| hidden | ✅ |
| date / email / url / tel / search / time, etc. | ❌ All degrade to text; no per-type UI or validation |

**Forms**: submit/requestSubmit/reset, constraint validation, FormData collection, label association, fieldset disabled cascading, and external association via `form=id` are all ✅; action submission and navigation are ❌ (only an event fires).

**Tags without a dedicated class**: p/h1-h6/ul/ol/li/table, etc. are handled as generic block/inline with **no UA styles**; table supports the Markdown table subset described below; basically avoid br/hr; video/object/embed are unimplemented; iframe has a **dedicated class** rendered by an offscreen system WebView, see the [WebView and iframe doc](webview).

**UA display defaults**: about 30 tags are inline (a, b, i, code, img, input, canvas, iframe, etc.); head/script/style/title/meta/option, etc. are display:none. table/thead/tbody/tfoot/tr/th/td use their corresponding table display values; cells default to top alignment and accept `align="left|center|right"`, with author CSS taking precedence. Other tags default to block.

For extension tags such as texture, sprite, and translation, see the [Extension Elements doc](extension-elements); for item, ingredient, and recipe, see [Minecraft Item and Recipe Elements](mc-elements); for container and slot, see the [Container guide](container). Unknown tags render as generic Elements without warnings.

## CSS Selectors

✅ Nearly everything common: basic selectors, the four combinators, attribute selectors (including the `i`/`s` flags), the full family of structural pseudo-classes (nth-child including An+B), state pseudo-classes (hover/active/focus/focus-within/disabled/checked, etc.), form pseudo-classes, `:not()/:is()/:where()`, `::before/::after`, and correct specificity and `!important` cascading.

🟡 `:focus-visible` degrades to `:focus`; `:nth-child()` doesn't support `of S`; unsupported pseudo-classes warn once and then never match.

❌ `:link :visited :target :lang() :dir() :has()`, `::first-line ::first-letter ::marker ::selection`.

## @-Rules and Style Sources

- ✅ Cascading across the three sources (style/link/inline), `@keyframes`, `@import` (recursively inlined, with a depth cap and cycle detection), shorthand expansion, css-wide keywords, CSS variables `var()` (with fallback, nesting depth 8); inline style keeps the full declaration list (duplicates are not collapsed — `cssText`/`getPropertyValue` read the last declaration, `setProperty` replaces all declarations of the property then appends — CSSOM semantics);
- 🟡 `@media` only supports min/max-width/height, orientation + `and`; `@font-face` only takes font-family and the first src url(), ignoring format(), multiple srcs, and other descriptors;
- ❌ `@supports @layer @page @container @scope`.

## Layout

**display**: block/inline/inline-block/flex/inline-flex/grid/inline-grid/none ✅; table/table-header-group/table-footer-group/table-row-group/table-row/table-cell ✅; `flow-root` ✅, list-item degrades to block; contents and other unknown values are all block.

**Box model**:

- ✅ Margin/padding (including auto centering); negative margins work in normal block flow, adjacent-block collapsing, Flex/Grid items, and absolute positioning, while negative padding is clamped to 0; margin collapsing, border shorthand, border-radius (including elliptical dual radii), border-image nine-slice, box-shadow (multiple, inset), box-sizing, width/height min/max, aspect-ratio, px/%/em/rem/vw/vh, min()/max()/clamp();
- ✅ the whole `outline` family (the `outline` shorthand plus `outline-width`/`outline-style`/`outline-color`/`outline-offset`): drawn outside the border box — it takes no space and does not touch the box model, and `outline-offset` accepts negative values (an inset focus ring); the line style follows border and always draws solid, `none`/`hidden` draw nothing; `outline-color`'s `auto`/`currentColor` takes the element's own `color` (currentColor stays black everywhere else) and the width keywords thin/medium/thick map to 1/3/5px; not on the transition whitelist (it jumps instantly);
- 🟡 Parent/child and empty-block negative margin collapsing, floats, tables, and other less-common combinations are not guaranteed to match browsers; calc() **only supports addition and subtraction** — no multiplication/division or nesting;
- ❌ border-style (everything draws as solid), border-width keywords (thin/medium/thick), fit-content/min-content/max-content, vmin/vmax/ch/ex, physical units.

**Positioning**: static/relative/fixed/absolute ✅ (absolute containing block rules are normal; known deviations: both-sides-auto anchors to the containing block origin instead of the static position, and transform/filter ancestors don't establish a containing block); z-index ✅.

**Floats and text wrapping.** Use `float: left | right | none` and `clear: left | right | both | none`. Apply `display: flow-root` to the wrapper to contain its floats. Direct Flex and Grid items follow their container's layout rules.

```html
<div style="display:flow-root">
  <img src="icon.png" style="float:left;width:48px;margin-right:8px">
  <p>This text wraps around the icon.</p>
  <div style="clear:both">This line starts below the floating image.</div>
</div>
```

**Sticky positioning.** Pair `position: sticky` with at least one non-`auto` edge using `top`, `right`, `bottom`, `left`, or the `inset` shorthand. The element keeps its place in layout, sticks to the nearest scrollport, and moves away when it reaches the end of its containing area. This works in normal flow, Flex, Grid, and table headers. `overflow: hidden` establishes a scrollport for sticky positioning. `overflow: clip` by itself lets the element look farther up the tree. This release covers horizontal writing and physical edge properties.

```html
<div style="height:120px;overflow:auto">
  <div style="position:sticky;top:0;z-index:1;background:white">List header</div>
  <div style="height:300px">Scrollable list content</div>
</div>
```

**Flexbox**: row/column, row-reverse/column-reverse, wrap/wrap-reverse (**including column-direction wrapping**: a definite-height container breaks into columns when the accumulated height overflows; justify-content within a column, align-content between columns, and align-items inside each column all apply; an auto-height container stays a single column per spec), the six justify-content values plus the `start`/`end`/`left`/`right`/`normal` aliases (`left`/`right` fall back to flex-start in column direction per spec), grow/shrink/basis (**`flex-basis: content` uses the natural size instead of collapsing**; an omitted basis in the `flex` shorthand is `0%` per spec), **min/max respected during distribution** (the flex base size is first clamped to the hypothetical main size, min winning conflicts; a grow item that hits its max freezes and redistributes the remainder to siblings, and once everything is frozen the leftover goes to justify-content), gap, auto margins, anonymous items, order, align-content (including `end`/`normal`, the latter behaving as stretch per spec) all ✅; anonymous text items (direct text) **soft-wrap** at the row container's content width ✅ (known MVP deviation: in mixed layouts text wraps at the full container width rather than its shrunken share, and multiple anonymous items each wrap at the full width independently); align-items/align-self **baseline ✅**: row direction aligns within the baseline-sharing group (with mixed align-self, only items whose computed value is baseline join the group — the rest keep their own alignment), wrap containers align per line, and column direction equals flex-start per spec; the `first baseline`/`last baseline` aliases equal `baseline` per spec.

**Grid**: explicit and implicit tracks; repeating `grid-auto-rows/columns` sizes; row/column auto-flow with dense packing; stable order; positive/negative line indexes, spans, named lines with occurrence indexes, template areas and generated area line names ✅. Tracks accept existing length units, percentages, calc(), auto, fr, min-content/max-content, minmax(), fit-content() and repeat(). Auto-fill retains empty tracks; auto-fit collapses empty tracks and adjacent gutters. Items/self alignment, auto margins, first/last baselines, content distribution, and safe/unsafe overflow alignment ✅. Anonymous direct text participates in placement, wrapping, painting and selection. Absolute children can use existing grid lines as their containing block. Grid, grid-template, grid-area, grid-row/column and place-* shorthands expand during declaration parsing and follow the cascade.

The nonstandard `grid-template-columns: 2` extension has been removed; use `repeat(2, auto)`. Invalid declarations are ignored as a whole; each axis is limited to 10,000 tracks. Row, column and two-axis `subgrid` support nested subgrids, inherited/local line names, name repeats, descendant intrinsic contributions, default/explicit gaps and edge box decorations. Descendants in subgridded rows share first/last baselines with parent items and sibling subgrids; baseline shims participate in each intrinsic sizing pass. Spanning min/max-content contributions and the intrinsic/final sizes of fractional tracks below 1fr are handled separately. Subgridded axes do not create implicit tracks; out-of-range placement is clamped to the inherited range. Masonry, RTL/vertical Grid and pagination are unsupported. Intrinsic track keywords do not add support for the equivalent width/height keywords. Example: `tests/grid-layout-test.html`.

**Table (automatic layout)**: `table/thead/tbody/tfoot/tr/th/td`, direct `table > tr`, arbitrary column counts, and ragged rows ✅. Headers and body share automatic columns based on minimum/preferred content widths. `width:auto` fits content within available space; `width:100%` fills the container. Text, inline content, images, padding, and separate cell borders contribute to measurement. Heights are remeasured at the assigned width; cells align at the top. Minimum content widths may overflow: use an outer `overflow:auto` wrapper. Cell `align="left|center|right"` attributes are supported; author CSS wins. Built-in `.table` themes now use native table layout.

`td/th` support `colspan` (1–1000) and `rowspan` (0–65534). Missing/invalid values default to 1; `colspan=0` becomes 1. `rowspan=0` extends to the end of the current row group; positive spans are clipped at group boundaries. Spanning constraints and fixed/percentage cell widths participate in automatic column sizing; rowspans distribute height according to content and row constraints. The first header group is placed first and the first footer group last; additional groups of either kind act as body groups. DOM order is preserved. Changing/removing spans and inserting/removing/hiding rows updates geometry and hit testing. Generic CSS `display:table-cell` elements do not interpret HTML span attributes.

This subset uses zero cell spacing and separate borders. `border-spacing:0` can also be used for browser previews; nonzero spacing is unsupported. ❌ caption/colgroup, inline-table, table-layout:fixed, border-collapse, full anonymous table box repair, and baseline/middle/bottom cell alignment. Table layout itself does not depend on a Markdown parser; see the [Mod-Specific API](apricity-api) for the built-in Markdown renderer. Example: [Table layout](../../../common/src/main/resources/assets/apricityui/apricity/tests/table-layout-test.html).

**Inline**: inline/inline-block line breaking, baseline alignment ✅; **vertical-align only has a real effect with baseline** — all other keywords are silently inert.

**Scrolling and clipping** ✅

- `overflow` accepts `visible`, `clip`, `hidden`, `auto` and `scroll`. With two values, the first controls the horizontal axis and the second controls the vertical axis, as in `overflow: hidden auto`. When one axis uses `auto`, `scroll` or `hidden`, the other axis computes `visible` to `auto` and `clip` to `hidden`.
- `scrollbar-gutter` defaults to `auto`. With horizontal text, `stable` reserves one side when vertical overflow is `auto`, `scroll` or `hidden`. `stable both-edges` reserves equal space on the left and right. Only a horizontal scrollbar takes space from the height. Text wrapping, Flex and Grid update when the available space changes.
- `scrollbar-width` accepts `auto`, `thin`, `none` and an AUI extension for pixel lengths. `none` hides the scrollbar and removes its gutter while keeping scrolling enabled. On `::-webkit-scrollbar`, `width` sizes the vertical track and `height` sizes the horizontal track. AUI adds one sixth of the track thickness on each side, so a 12px vertical track occupies 16px.
- AUI supports `scrollbar-color` (`auto` or thumb and track colors) and custom styles for `::-webkit-scrollbar`, `-track`, `-thumb`, `-thumb:hover` and `-corner`, including `background-color`, `border-radius` and `display:none`. Smooth scrolling is built in. AUI does not parse `scroll-behavior` or scroll-snap properties.

## Painting and Visuals

| Property | Support | Notes |
| --- | --- | --- |
| color, background-color, opacity | ✅ | |
| background-image | 🟡 | url(), linear-gradient, repeating-linear-gradient, layered multiple backgrounds; no radial/conic |
| background-repeat | 🟡 | `space` is treated as plain repeat |
| background-size/position/shorthand | ✅ | |
| background-attachment/origin/clip/blend-mode | ❌ | |
| object-fit / object-position | ✅ | |
| image-rendering | ✅ | `auto`/`smooth`/`high-quality`/`pixelated`/`crisp-edges`; applies to `<img>`, `<texture>`, `background-image`, `border-image`, `mask-image`, `<canvas>` and `<svg>`; `auto` is smooth scaling like browsers, `smooth`/`high-quality` are linear, `crisp-edges` is nearest in both directions, `pixelated` is nearest when enlarging and behaves like `auto` when shrinking; `<texture>` cannot report its intrinsic size, so `pixelated` there is treated as enlarging |
| visibility | 🟡 | collapse is equivalent to hidden |
| clip-path | 🟡 | polygon/circle/ellipse/inset; polygon accepts a nonzero/evenodd prefix (both filled as nonzero) and fills concave shapes via ear clipping; circle/ellipse default to closest-side when the radius is omitted; inset's round radii are ignored |
| mask | 🟡 | mask shorthand + mask-image/mode/repeat/position/size/clip/origin/composite: url(), linear-gradient, per-layer compositing (add/subtract/intersect/exclude ≈ source-over/source-out/source-in/xor), alpha and luminance modes (mixed-mode layer stacks fall back to alpha), mask-clip/origin with border-box/padding-box/content-box/no-clip (margin-box/fill-box etc. treated as border-box); layers that are still loading are skipped (content stays visible, repainted on load); unavailable/invalid layers are treated as transparent black per spec — when every layer is unavailable, the element is masked out entirely, matching browsers (when a paintable layer is also present the unpaintable one is still just skipped); like filter, has no effect inside world windows |
| filter / backdrop-filter | 🟡 | blur/brightness/contrast/saturate/sepia/grayscale/invert/hue-rotate/opacity/drop-shadow, animatable; functions apply in a fixed order (brightness→contrast→saturate→sepia→grayscale→invert→hue-rotate), not the written order |
| transform | 🟡 | translate/rotate/scale on each axis, all angle units; **no skew, matrix, perspective** |
| transform-origin | ✅ | |
| rotate as an independent property | ✅ | translate/scale as independent properties ❌ |
| mix-blend-mode | 🟡 | 17 CSS Compositing and Blending Level 1 operators, including `plus-lighter`; rendered through an offscreen FBO and backdrop snapshot. |
| isolation | 🟡 | `auto` and `isolate` establish an independent compositing group; nested groups are supported. |
| contain / will-change | ❌ | |

## Text

- ✅ font-family (@font-face + fallback chain), font-size, line-height, text-indent, letter-spacing, the six white-space values, **word-break (normal/break-all/keep-all, with basic CJK detection)**, text-overflow:ellipsis, line-clamp, direction;
- 🟡 font-weight (bolder/lighter map fixed to 700/300, not computed from the parent's weight); **font-style only honors oblique — italic does not trigger italics**; text-align's **justify is equivalent to start**; text-decoration only has underline/line-through; text-stroke supports the shorthand, px widths (including fractions), and color; text-shadow supports multiple layers, color/currentColor, px/em/rem/vw/vh lengths, and blur, with blur approximated by a 13-tap Gaussian kernel rather than pixel-identical browser rendering;
- ✅ `overflow-wrap` (alias `word-wrap`) is inherited and defaults to `normal`. When soft wrapping is allowed, both `break-word` and `anywhere` can split a word too long to fit on a line. Only `anywhere` counts those extra breaks when calculating the `min-content` width. A `<textarea>` defaults to `break-word` and accepts CSS overrides.
- ❌ font shorthand, text-transform, word-spacing.
- Non-standard extensions: `selection-color` (selection color);
- The default font size is fixed at **16px** (web semantics: font-size equals the rendered pixel size, and em/rem are based on 16px as well).

## Color, Interaction, Animation

**Color**: the whole hex family, rgb/rgba old and new syntaxes, hsl/hsla, transparent ✅; `color(srgb-linear r g b / a)` is parsed into a linear-light working color (components are retained through the renderer's 16x SDR bound); `dynamic-range-limit` accepts `standard`, `constrained`, `no-limit`, numbers, and percentages and maps the working range in the filter shader. Ordinary 8-bit framebuffers still clamp presentation above SDR white. Only 26 named colors (CSS has 148); **currentColor resolves to black** (except inside SVG); hwb/lab/lch/oklch ❌.

**Interaction**: common cursor values + `url()` custom cursors ✅ (move/wait/grab, etc. fall back to the arrow); user-select, pointer-events, accent-color, appearance, resize (textarea) ✅; focus rings are drawn with `outline` (see the box model under "Layout").

**Pseudo-element content**: only a single quoted string; attr()/counter()/url()/multi-part concatenation ❌.

**transition**: shorthand, comma lists, all, delays, interruption and reverse redirection ✅; but **animatable properties are a whitelist** — opacity, width/height, transform, filter, color, background-color, the four position edges, margin/padding, border-width, border-radius, box-shadow, gap/row-gap/column-gap, and grid-template-columns/rows; anything outside the list jumps instantly. Grid tracks interpolate numeric lists of equal length: lengths, percentages and linear calc() can mix, while fr interpolates only with fr (including 0fr → 1fr). Track-count changes, named lines, repeat()/minmax()/fit-content(), and auto/min-content/max-content/subgrid remain discrete. Grid interpolation in @keyframes is not included.

**animation**: the full shorthand family, multiple animations, the four direction/fill-mode values, steps/cubic-bezier ✅; for interpolation, transform/filter/box-shadow have dedicated interpolation, the rest use generic numeric/color interpolation, and discrete properties don't animate.

## Rendering Layer

- Text: custom fonts raster per-glyph with AWT (1:1 at the glyph's on-screen physical size, tinted at draw time) into a shared atlas; MC fonts use the vanilla pipeline;
- Images: UV windows, multi-layer tiling, nine-slice, batching;
- Masking: stencil template masks (including rounded corners), scissor, scroll clipping;
- Filters: offscreen FBO, separable blur;
- Canvas 2D: full path API, gradients/patterns, ImageData, Path2D (all SVG path commands), OffscreenCanvas; no conicGradient, no WebGL;
- SVG: basic shapes + path (including arcs, evenodd) + fill/stroke family + currentColor, output as a bitmap at 4x supersampling; no g/defs/use/text, gradients, filter, transform attributes, or nested svg.

## About Pixel-Level Parity

Internally the framework validates layout with WPT geometry snapshot comparison (mechanism in [wpt.md](wpt)). Currently very few pages are pixel-identical to Chromium, and the differences come almost entirely from the gaps listed above (no UA styles, vertical-align, etc.). Common negative margins used in UI layouts are supported; this doesn't affect its target scenario — hand-written UI — but it does mean **don't expect arbitrary third-party web pages to be presentable when moved over**.
