# AUI Page Development and Debugging (For AI)

## Mandatory rule: do not call low-level AUI methods

**This applies to Java mods, KubeJS, and page scripts. Use only documented public APIs.** Do not manually commit layouts, recalculate styles, update scroll metrics, or invalidate render caches. Do not use reflection to bypass this rule.

**`public` does not mean stable API.** Internal methods can change substantially, change signatures, or disappear even between patch releases, causing compiled mods to throw `NoSuchMethodError` at runtime. If the documented API cannot meet a requirement, report the missing capability instead of using internal methods.

You are writing pages for, or debugging running pages of, the Minecraft mod ApricityUI (AUI). **This file covers every rule needed to produce working pages.** Finer details live in the GitHub repository (see the end of Step 7) — read them if you can fetch them; if you can't, this file is authoritative.

Setting the tone first: AUI pages are plain HTML/CSS/JS. Most commonly used browser features work, so just write them the normal web way. Only two caveats: don't use overly obscure features, and don't make structure and styling excessively complex. What genuinely needs attention is the mod's own stuff — paths, page configuration, the four UI forms, containers, debugging — none of which comes from web experience. It's all below.

**If the request mentions multiple themes, light/dark mode, live switching, a shared theme or support for all built-ins, read [Multi-theme UI development](#multi-theme-ui-development) in Step 5 first.** Decide which themes and windows participate and who owns changes before styling the first page. Do not build around one skin and then patch every other skin.

## What This Mod Is

AUI lets you build Minecraft UIs with HTML/CSS/JS. It is not an embedded browser: HTML parsing, CSS layout, and rendering are a self-built engine. Targets that support page scripts use Rhino (`var` + plain `function` is the safest style). One HTML file is parsed into one Document, which is placed into one of four hosts for display.

**First confirm the loader and Minecraft version**: page scripts and KubeJS bindings are not available on every target. Forge 1.20.1 and NeoForge 1.21.1 support page scripts and the `ApricityUI` KubeJS bindings; NeoForge 26.1 supports page scripts but has no KubeJS bindings; Fabric 1.20.1, 1.21.1, and 26.1 currently execute no page scripts and provide no KubeJS bindings. Page scripts run on KubeJS when it is installed, otherwise on the standalone Rhino runtime, and are skipped (pages still render) when neither is present. HTML/CSS still render without page scripts, but JS-dependent interactions will not run. See the [overview](guide/overview#loader-and-script-support) for the full matrix.

The resource manager, DevTools, and resource reload each have an MC key action, and **all are unbound by default**. Bind them in Minecraft's Controls settings before use; Left Alt is bound by default to release the mouse while held. This guide refers to the actions by name rather than assuming specific keys.

## Step 1: What Environment Are You In?

### Environment A: Java mod development (AUI as a dependency)

Signs: you're in a mod project (build.gradle, Java sources present), with AUI as a dependency.

- Unified entry point: static methods of `com.sighs.apricityui.ApricityUI`: `createDocument(path)`, `screen(path)`, `menu(player, path).bind(...)`, `createWorldWindow(path, pos, distance)`, `getDocument(path)`, `getDocumentByUUID(uuid)`;
- **Do not call `commitScrollMetricsFromLayout()`, `recomputeStyleSelf()`, or their overloads.** The two no-argument methods exist only for compatibility with older mods. Let the framework update styles after class or inline style changes. Read dimensions with `getBoundingClientRect()` and scroll with `scrollTo()` / `scrollBy()`;
- **Thread rule**: all DOM/host operations must happen on the client thread. In async callbacks (network packets, thread pools), wrap with `Minecraft.getInstance().execute(...)` before touching a page, or you'll get sporadic crashes;
- **Null convention**: `createDocument` returns null when the resource is missing — null-check it;
- **Refresh invalidation**: page refresh/reload rebuilds the entire DOM; old Element references and listeners all go stale — re-query them.

### Environment B: Modpack / server, writing UI with KubeJS

Signs: you're in an instance directory or a modpack repo, writing scripts under `kubejs/`.

- On Forge 1.20.1 and NeoForge 1.21.1, the global object `ApricityUI` is injected into KJS. The method sets of client scripts and server scripts **do not overlap**: the client side manages UIs (createDocument/screen/createWorldWindow), the server side manages containers (menu). Check the compatibility note above for other targets;
- **Creating ≠ showing**: `createDocument(path)` creates an Overlay and shows it immediately; calling `Document.createInWorld(path)` alone shows nothing; full-screen UIs need `screen(path)`; containers must be opened server-side with `menu(...).bind(...)`.

## Step 2: Path Rules

- All resources use **logical paths**: `screens/home.html`. No `assets/...` prefix, no disk paths;
- Page files actually live under `<game directory>/apricity/` (e.g. `<game directory>/apricity/screens/home.html`); after writing, trigger **Reload Resources** so the mod picks them up;
- Inside a page, reference CSS/images/fonts with relative paths (relative to the current HTML); a leading `/` means the logical resource root;
- The only exception: a `<texture>`'s src is an MC ResourceLocation (`minecraft:textures/item/diamond.png`), not a logical path.

## Step 3: Page Metas (Required on Every Page)

Placed in `<head>`, read only at page creation and refresh:

```html
<meta name="aui-viewport" content="mode=browser">
<meta name="aui-mouse-events" content="intercept">
```

- **aui-viewport**: `mode` defaults to `browser` (follows the window; first choice for Screen); `mode=fixed,width=N,height=N` fixed logical size (**WorldWindow must use this**, otherwise the default 1920 width makes the panel enormous in the world); `mode=gui` follows MC GUI scale (for compatibility with old pages). Zoom parameters `zoom/min-zoom/max-zoom/zoom-step/user-scalable` are optional; `user-scalable=false` disables Ctrl+wheel / Ctrl+`+`/`-` / Ctrl+`0` zoom;
- **aui-mouse-events**: the page only intercepts the mouse if you write `intercept`. **Any page with interactive elements must set it**, otherwise clicks fall through to the game instead of the page; purely presentational Overlays should not set it (let clicks pass through);
- **aui-hyphen-break** (optional): `content=none` disables automatic wrapping after `-`, useful for numbering or version strings that should stay intact; enabled by default;
- **aui-preload** (optional): with `<meta name="aui-preload">`, the page is parsed and its styles precompiled during startup/resource-rescan scans, making the first open faster; without it, the page is built lazily on first open.

## Step 4: Choose a Host

The same HTML works across all four hosts; the difference is where it appears and who opens it:

| What you want | Host | How to open | Key points |
| --- | --- | --- | --- |
| Full-screen UI: settings pages, menus | Screen | KJS `ApricityUI.screen("screens/x.html")`; Java `Minecraft.getInstance().setScreen(new ApricityScreen(path))` | Configure metas as above |
| HUD, persistent status, notifications | Overlay | KJS/Java `ApricityUI.createDocument("overlays/x.html")` | Shows on creation; don't set intercept for purely presentational ones |
| Inventories, machines — operating on **real items** | Container Screen | **Only** server-side `ApricityUI.menu(player, path).bind(...)` | See Step 6 |
| Display screens in the world, labels above heads | WorldWindow | `ApricityUI.createWorldWindow("world/x.html", pos, 32)` (in Java the second parameter is a Vec3) | Page must use a `mode=fixed` viewport; shows on creation |

WorldWindow additions: the parameter order of `setRotation(Vec3)` is `(pitch, yaw, roll)` (easy to get backwards); `setFacing(true)` faces the player; `setFollow(true)` + `setFollowFactor(0.3)` follows the view (the above-head label usage); the distance constructor parameter is the interaction ray distance, while `setMaxDisplayDistance` is the display distance — don't mix them up.

**Driving an already-open page from game code**: `ApricityUI.getDocument(path)` returns a **list** (the same path can have multiple instances open):

```javascript
var docs = ApricityUI.getDocument("screens/hello.html");
if (docs.length > 0) {
    docs[0].getElementById("status").textContent = "HP: 20";
}
```

To manage a specific instance precisely: keep the object returned by `createDocument`, or use `getDocumentByUUID(uuid)`.

## Step 5: Writing the Page

Write it the normal web way, keeping in mind these mod-specific points:

**Do not depend on browser default styles.** Reuse AUI components. Use a numbered theme for switchable pages; reserve classic Ore for its own component and token system.

**Hang initialization on DOMContentLoaded**: refresh rebuilds the page, and all old references go stale. Wrap initialization code in a function and attach it, so it re-runs on every rebuild:

```javascript
function init() {
    var btn = document.getElementById("ok");
    if (!btn) return;
    btn.addEventListener("click", function () { /* ... */ });
}
document.addEventListener("DOMContentLoaded", init);
```

**A few differences in the JS environment**: the keyboard modifier is `controlKey`, not `ctrlKey`; event coordinates are already page logical coordinates — **do not multiply** them by any scale factor; `fetch(url)` only supports single-argument GET, and `response.json()` is called synchronously inside `then`; there is no WebGL/XHR/WebSocket/full Promise. DOM query and mutation, event capture and bubbling, localStorage, Canvas 2D, timers, ResizeObserver/IntersectionObserver/MutationObserver are all available. IntersectionObserver is delivered asynchronously after document-frame commits and supports root/rootMargin/scrollMargin/threshold, trackVisibility, and delay. Cross-Document/cross-origin observation is unavailable, and complex compositor occlusion is not guaranteed to be pixel-perfect.

**Extended elements** (MC-oriented tags beyond the standard ones; all are ordinary DOM elements, and all must be given CSS width and height):

| Need | Syntax | Key points |
| --- | --- | --- |
| Game textures | `<texture src="minecraft:textures/item/diamond.png">` | src is a ResourceLocation; sampling follows `image-rendering` (smooth by default, `pixelated` for pixel art) |
| Atlas frame animation | `<sprite src="images/coin.png" steps="8" direction="right" duration="640ms" loop="infinite">` | src is a logical path; direction is the atlas layout direction |
| Localized text | `<translation>item.minecraft.diamond</translation>` | Follows the game language; no parameter interpolation |
| Vector icons | `<svg viewBox="0 0 24 24"><path d="..." fill="currentColor"></path></svg>` | Supports basic shapes and path; no gradients/defs/transform |
| Scripted drawing | `<canvas>` | 2D context, API close to the browser's |
| Theme switching | `<theme-switcher></theme-switcher>` | Floating draggable button in the bottom-right corner; opens a picker listing the built-in themes (`/apricityui/theme/<name>/<name>.css`). Picking one reskins the page and dispatches a bubbling `aui-theme-change` (`detail` is the theme id). The button and list reuse the active theme's `.icon-button` and `.menu` styles. Write the paired tag — an HTML parser ignores the self-closing slash on custom tags and would swallow the rest of the page |

**Markdown**: to display Markdown in a page, render it with `ApricityUI.renderMarkdown(md)` and assign the HTML to `innerHTML` (on the Java side, `com.sighs.apricityui.util.Markdown.render`); don't wire up another parser. For untrusted content use `renderMarkdownSafe`, but it only escapes a few container tags and is not a sanitizer. AUI has no default heading/list styles, so add CSS for the result.

**Choose the theme system first.** For new game UIs use `t17-compixel-dark` or `t18-compixel-light` (system fonts, no Compixel.ttf). For switching, use the [multi-theme workflow](#multi-theme-ui-development). The classic `ore` example below is for maintaining fixed-skin pages only; it is not in the numbered picker:

```html
<link rel="stylesheet" href="/apricityui/theme/ore/ore.css">
<body class="ore-theme">
```

**Before using Ore, read the complete resources. Do not infer its appearance from the class-name summary below.** Obtain them in this order:

1. If the current workspace is an AUI checkout, read these local source files in full:
   - Documentation: `docs/guide/ore-theme.md`
   - Complete theme source: `common/src/main/resources/assets/apricityui/apricity/apricityui/theme/ore/ore.css`
   - Complete component example: `common/src/main/resources/assets/apricityui/apricity/apricityui/theme/ore/example.html`
2. If those local files are unavailable, retrieve and read the complete online files (not truncated excerpts):
   - Documentation: [ore-theme.md](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/refs/heads/snow/docs/guide/ore-theme.md)
   - `ore.css`: [complete theme source](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/refs/heads/snow/common/src/main/resources/assets/apricityui/apricity/apricityui/theme/ore/ore.css)
   - `example.html`: [complete component example](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/refs/heads/snow/common/src/main/resources/assets/apricityui/apricity/apricityui/theme/ore/example.html)
3. Only when neither the local nor online resources can be obtained should this section's quick reference be used as a fallback. In that case, do not invent undocumented classes, tokens, or component behavior.

While reading, verify the `.ore-theme` root rules, `--ore-*` tokens, complete component DOM structures, state and variant classes, default dimensions and backgrounds, responsive rules, and browser-support limitations. Business CSS should use theme tokens and add only layout or domain-specific differences; do not redraw existing components such as `.card` and `.progress`. For overlays, specifically check whether the theme root paints a full-page background.

Classic Ore uses `.ore-theme`, `--ore-*` and markup such as `.progress > .progress-bar`. Inspect `apricityui/theme/ore/example.html` before adapting an existing Ore page. Use real tables, not a four-column grid on `tr`. For switchable Ore styling start with `t01-ore`, not `ore`.

### Multi-theme UI development

Use **one business DOM, one layout stylesheet and one source of theme state**. Change stylesheets and scopes without rebuilding the page or losing inputs, focus, selection, scroll position or drafts.

#### Decide what participates

| Requirement | Approach | Avoid |
| --- | --- | --- |
| All built-ins on one page | Start with one numbered skin and `<theme-switcher></theme-switcher>` | Duplicating discovery or reloading the skin after the picker applies it |
| Only light/dark, a curated list or a specific order | Provide your own picker for approved IDs, e.g. `t17-compixel-dark` and `t18-compixel-light` | Hiding rows or patching the built-in registry; it lists all discovered themes |
| Several windows follow one preference | Let the host coordinate every participating Document | Assuming sheets, events or storage synchronize across documents |
| Fixed skin or a window with special slot constraints | Explicitly choose fixed or following; a fixed page neither subscribes nor writes the global choice | Disabling a theme everywhere to work around a single layout |

Check the **installed version** first. The source directory is `common/src/main/resources/assets/apricityui/apricity/apricityui/theme/`; JAR paths start at `assets/`. Read the core contract in [theme-spec.md](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/snow/common/src/main/resources/assets/apricityui/apricity/apricityui/theme/theme-spec.md), the markup and switching flow in [t00-example.html](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/snow/common/src/main/resources/assets/apricityui/apricity/apricityui/theme/t00-example.html), then the target CSS and adjacent `SKILL.md` where present. The online `snow` branch may be newer than the dependency. In an existing project, locate its theme controller, window construction and reload paths, and generated markup before introducing new code.

#### Runnable single-page example

Save as `screens/theme-demo.html` on a client with page scripts. Type a long name, change themes, preview it, then close and reopen the dialog. This example owns only this document and does not save preferences. Without page scripts, keep the markup and native switcher and bind the preview, close and change listeners in client Java.

```html
<!doctype html>
<html>
<head>
  <meta name="aui-viewport" content="mode=browser">
  <meta name="aui-mouse-events" content="intercept">
  <link rel="stylesheet" data-theme-css href="/apricityui/theme/t17-compixel-dark/t17-compixel-dark.css">
  <style>
    body.demo-page { margin:0; height:100vh; overflow:auto; background-color:var(--canvas); color:var(--ink); }
    .demo-main { max-width:560px; margin:0 auto; padding:64px var(--space-3); }
    .demo-row { display:flex; align-items:center; gap:var(--space-2); }
    .demo-name { flex:1 1 0; min-width:0; overflow:hidden; white-space:nowrap; text-overflow:ellipsis; }
    .demo-row .badge { flex:0 0 auto; }
    .demo-note { color:var(--ink-muted); font-size:var(--font-sm); }
    .demo-result { word-break:break-all; }
  </style>
</head>
<body class="demo-page t17-compixel-dark-theme">
  <main class="demo-main">
    <section class="card">
      <div class="card-header">Profile</div>
      <div class="card-body">
        <div class="demo-row">
          <span class="demo-name" id="theme-id">t17-compixel-dark</span>
          <span class="badge badge-success">Ready</span>
        </div>
        <div class="form-group">
          <label class="form-label" for="name">Name</label>
          <input class="form-input" id="name" type="text" value="Player">
        </div>
        <p class="demo-note">Try another theme before previewing.</p>
        <button class="button button-primary" type="button" id="preview">Preview</button>
      </div>
    </section>
  </main>
  <div class="modal-backdrop" id="dialog">
    <div class="modal-dismiss" id="dismiss"></div>
    <div class="modal" role="dialog" aria-labelledby="caption">
      <div class="modal-header" id="caption">Preview</div>
      <div class="modal-body demo-result" id="result"></div>
      <div class="modal-footer"><button class="button" type="button" id="close">Close</button></div>
    </div>
  </div>
  <theme-switcher></theme-switcher>
  <script>
    document.addEventListener("DOMContentLoaded", function () {
      function byId(id) { return document.getElementById(id); }
      function closeDialog() {
        byId("dialog").classList.remove("open");
        byId("preview").focus();
      }
      byId("preview").addEventListener("click", function () {
        byId("result").textContent = byId("name").value;
        byId("dialog").classList.add("open");
        byId("close").focus();
      });
      byId("dismiss").addEventListener("click", closeDialog);
      byId("close").addEventListener("click", closeDialog);
      document.addEventListener("aui-theme-change", function (event) {
        byId("theme-id").textContent = event.detail;
      });
    });
  </script>
</body>
</html>
```

#### Write layout, not a second skin

- **Canvas**: paint full pages with `background-color:var(--canvas)`. Opt into full-page artwork with `theme-canvas` on `body` and preserve it across switches. HUDs, floating windows and containers that show the game behind them should omit both and paint only their panels. `.vapor-canvas`, `.oil-canvas` and `.mecha-canvas` are local decorations, not layout dependencies.
- **Color pairs**: pair `--surface` or `--surface-deep` with `--ink` and `--ink-muted`, borders with `--edge`. For custom text or links inside a contrasting header or selected row, prefer `color:inherit`. Do not use white, `--gold` or `--green` as generic text. Prefer `.button.button-primary` and `.badge.badge-warning` to guessing the foreground of an accent fill. `--primary`, `--ink-on-accent` and `--font-display` are optional; provide a compatible fallback such as `var(--primary, var(--color-primary))`. Audit icons, SVG, Canvas and generated inline styles too; refresh cached drawings after changes.
- **Dimensions**: inherit fonts and line heights. Do not force Ore fonts or clip inputs with fixed heights and padding. Let long names shrink beside non-shrinking badges as above; offer the full value in details. Wrap help text, stack labels and values in narrow columns. In a height-constrained flex column give header and footer `flex:0 0 auto`, the middle `flex:1 1 0; min-height:0; overflow:auto`. Check `min-width` and `min-height` throughout the shrinking chain. Keep `.table-wrap` horizontally scrollable around real tables. Do not globally disable wrapping to fix one English header.
- **Contract**: prefer `.form-select` over `.form-select-2`. Pass `--value:40%` to numbered `.progress` and `.slider`; `.slot` is decorative, not a real `<slot>`. Prefix app classes and scope layout overrides, e.g. `.my-page .my-control`. A dynamically loaded theme can follow app CSS. Don't rely on source order, global `.button`/`.active` rules or blanket `!important`. Reserve the `-theme` suffix on `body` for scopes; the switcher removes old ones.
- **State**: let `.modal-backdrop.open` control dialog visibility, not an independent `display:none` on `.modal`. Remove `.hidden` or `[hidden]` before showing (`hidden="false"` still exists). Keep selected, expanded, invalid and disabled states consistent with actual behavior. A `.disabled` class alone does not stop events. Preserve focus outlines and restore focus on close.

#### Custom selection, multiple documents and persistence

**The native picker alone needs no extra loader.** `aui-theme-change` reports a successful switch, not a command to initiate one. In Java use `document.addEventListener("aui-theme-change", event -> { /* event.detail is the ID */ });`. Do not call picker internals. For custom selection, restore or synchronization:

1. Map approved IDs to **ordered** sheets and scopes. The usual pair is `/apricityui/theme/<id>/<id>.css` and `<id>-theme`. For `t09-arwes-transparent`, apply `t08-arwes` then `t09-arwes-transparent`, both links and both classes. Save and highlight t09; remove both when leaving it for an unrelated theme. Compixel t17 and t18 are independent. Never build paths directly from unchecked stored values.
2. In each document start with the matching body class and a `data-theme-css` link in `head`. Never mark app CSS. Invalidate previous requests even when selecting the current theme again. Attach `load`/`error` listeners before inserting new links in order. Keep the old theme until all new sheets succeed, then swap only theme classes, remove stale theme links and update selection. On error, timeout or supersession, remove only that request's new links. A fixed delay does not mean success.
3. One controller owns the confirmed ID. On native success update other following windows only. Route custom success through the same handler; it won't emit a native event automatically. Prevent competing writers and feedback loops. Handle all live instances, newly opened pages and reloads, reacquiring documents and rebinding listeners. Cancel pending work on disposal. Read geometry after layout updates without forcing engine internals.
4. If persistence is requested, store the successful ID under an app key like `my_mod.ui.theme.v1` in `localStorage` or client config. Check the allowlist and dependencies when restoring. Keep the default on missing, disabled, corrupt or unavailable themes. Storage failures must not block switching. Do not write every tick, share the demo's `t00-theme` key, let a fixed window overwrite the preference or wait for cross-document `storage` events (unsupported).

#### Acceptance and diagnosis

- Start with t17/t18, then t01, t02 CJK text, t08→t09→ordinary, t10 thick edges, t12 tracking, t13–t15 artwork and t16 accent colors. For all-theme claims enumerate actual runtime entries and check every business page and dynamic dialog, not just these samples.
- Check 1440/390/320 widths or equivalent windows, zoom, long Chinese and English text, empty/full lists, hover, press, focus, disabled, selected, expanded and invalid states. Switch mid-edit; open, close and reopen dialogs. Scroll to the last item, try rapid A→B→A, missing sheets and reloads. For shared or persisted themes, include multiple instances, new and fixed windows and a client restart.
- Compare text against the final composited background. Aim for 4.5:1 for small text; investigate anything below 3:1. Check icons, ticks, slider thumbs, clipping, decorations and hit targets. Reproduce without app CSS: app-only failures suggest layout, cascade or hardcoding; a failing minimal theme fixture points to the theme; cross-theme paint/input failures need an engine reproduction, not private APIs.
- Record theme ID, page/state, language/viewport, outcome and screenshot. Distinguish browser checks, game checks and untested cases. A successful build, a demo or a default-theme screenshot is not all-theme verification.

## Step 6: Container Pages (Real Items)

HTML declares the structure, the server binds the data source — both halves are indispensable:

```html
<container id="saved_data" bind="saved_data" primary="true" size="9"></container>
<container id="player" bind="player" layout="preset:player"></container>
```

**Fixed container ids** (the easiest pitfall to fall into):

| Server-side bind method | Required HTML id |
| --- | --- |
| `player()` | `player` |
| `saveddata(name, cap)` | `saved_data` |
| `blockEntity(pos)` | `block_entity` |
| `entity(id)` | `entity` |

If the ids don't match → all slots degrade into display-only slots. The first parameter of `saveddata("machine_data", 9)` is the server-side data name, not the HTML id.

Rules:

- An empty container with `bind` and `size` auto-generates its slots; `bind="player"` automatically gets 36 slots, and `layout="preset:player"` arranges them in the vanilla inventory layout;
- When hand-writing `<slot slot-index="N">`, N is the local index within the container; slot filters use `.slot("selector")` with the existing CSS selector syntax, such as `#fuel`, `slot.fuel`, or `slot[slot-index="N"]`, so an id is not required. Automatic, repeated, and implicit-index slots can also be selected;
- Slots opened UI-only (`screen(path)`) are all display-type — **a real container must be opened server-side with `menu(player, path).bind(b -> b.blockEntity(pos).player())`**;
- The shift-click direction is determined by the server-side bind order (the first non-player bind is primary); the HTML `primary="true"` cannot change that;
- After a non-player binding, chain `.slot("slot.fuel").filter(FilterUtil)` to restrict insertion into slots matched by an existing CSS selector; `#fuel` and `slot[slot-index="0"]` are also valid, and an HTML id is not required. `player()` exposes neither `slot(...)` nor a filter API. `FilterUtil` provides `ANY`, `NONE`, `EMPTY`, `item`, `tag`, `custom`, `allOf`, `anyOf`, `not`, plus `and` / `or` / `negate` composition. Filtering affects only the current menu's insertion path and still obeys underlying inventory restrictions;
- `<recipe type="crafting_shaped">minecraft:iron_ingot</recipe>` matches an output item ID and type, cycling through matching recipes every second and pausing on hover. It is presentational and occupies no menu slot; see [Minecraft Item and Recipe Elements](guide/mc-elements) for item expressions and supported recipe types.

## Step 7: Debugging (Focus: Features the Mod Provides for AI Debugging)

### Built-in capabilities (available as soon as the mod is installed — prefer this set)

AUI ships a built-in closed loop for the "AI on the outside, game running" scenario: **edit files → auto reload → auto screenshots → read logs**. Both switches are under `[debug]` in `config/apricityui-client.toml`:

```toml
[debug]
autoReload = true         # watches file changes, hot-reloads automatically
aiAutoScreenshot = true   # auto screenshot every second
```

**File hot reload (autoReload)**: when enabled, the mod continuously watches `.html/.css/.js` files under the resource directory; saving takes effect immediately, with no need to trigger **Reload Resources** manually. Reloads are page-precise: a CSS change only re-attaches styles to the pages that reference it (upstream files in the `@import` chain count too), with **DOM and JS state fully preserved** — tweaking styles won't lose the page's live state; an HTML/JS change only refreshes the corresponding pages; a newly created HTML file only registers a template and touches no pages; changing a file not referenced by any open page does nothing at all. This is the AI's development loop: directly edit the page files under `<game directory>/apricity/`, the changes take effect automatically, then verify via screenshots.

**Auto screenshots (aiAutoScreenshot)**: when enabled, **a screenshot of the game is taken automatically every second**, written to `<game directory>/screenshots/aui/` (only the latest 20 are kept). Just read the newest PNG in that directory to see the page's actual rendered result — whether the layout is right, whether styles took effect, what an error looks like — without asking the user to describe it.

**Logs**: script errors and CSS parsing problems are all in `logs/latest.log`; search for the `[AUI JS]`/`[AUI CSS]`/`[AUI HTML]` prefixes — errors come with resource paths.

These three need no external tools and are the debugging baseline.

### Direct MCP connection to running pages (external tool — use it if you can get it, skip it if you can't)

The mod has a built-in debug service (`[debug] remoteDebug = true`, local `ws://127.0.0.1:25321/apricity`, connection credentials written to `run/apricity/debug.json` — **do not commit or share it**), but **the client tools for connecting to it are not distributed with the mod**. They live in the `tools/` directory of the GitHub repository [Tower-of-Sighs/AUI](https://github.com/Tower-of-Sighs/AUI):

- You're working in a clone of this repo (local `tools/` exists) → use them directly;
- Not in one → try fetching from GitHub (raw files look like `https://raw.githubusercontent.com/Tower-of-Sighs/AUI/snow/tools/apricity-mcp/server.mjs`; requires Node 20+ and `npm install`);
- **If you can't fetch them, give up on this route** — the built-in trio already covers "see the rendered result, see errors, edit files to verify"; when you need interaction verification like clicking buttons, ask the user to bind and open DevTools on your behalf.

When available, two ways to connect:

1. **MCP bridge** `tools/apricity-mcp/server.mjs`, configured into an MCP client (env pointing at debug.json). Tools: `apricity_documents` (list Documents to get targetIds), `apricity_snapshot` (DOM tree), `apricity_query`/`apricity_inspect` (query elements), `apricity_wait_for` (wait for elements), `apricity_hover/click/fill` (simulate input);
2. **Node client** `tools/apricity-debug-client.mjs`: `connect()` reads debug.json by default; `documents()` → `attach(targetId)` → `page.locator("#save").click()`.

**Debugging discipline** (applies only after connecting to the debug service):

- targetIds go stale after a page reloads/rebuilds — every autoReload trigger changes the targetIds, so **re-call `documents()` before operating**; never hardcode them;
- The protocol **has no evaluate** — you cannot execute arbitrary JS. Ways to verify logic: modify the page to add console output (takes effect immediately with hot reload), or observe DOM results via inspect/query;
- click requires the element to be visible, have size, and have an unobstructed center point; fill only works on editable input/textarea;
- If the page isn't open, you can't reach it — have the user open the page (or provide the open code) first, then debug.

### Typical AI Debugging Workflow

1. Confirm `autoReload` and `aiAutoScreenshot` are on;
2. Edit page files → auto reload takes effect;
3. Read the latest screenshot in `screenshots/aui/` to see the rendered result;
4. For errors, look in `logs/latest.log`;
5. If you have MCP, use it to query the DOM and simulate operations for interaction verification; if not, ask the user to bind and open DevTools and look for you — its DOM tree, pick mode (click a page element to locate it in the tree), the Inspector's matched CSS rules list (which rule wins, what overrides it, and which file it comes from), and the console (script output and errors) cover most troubleshooting. You tell the user what to look at and have them relay the results back to you.

### Detailed Docs Are Also on GitHub

Finer material (full mod API, CSS support checklist, extended-element attribute tables, complete parameters for each host, etc.) is in the `docs/` directory of the same GitHub repository. **If you can access GitHub, pull the relevant topic docs and read them; if you can't, this file is authoritative** — this file covers every rule needed to produce working pages.

## Pre-Delivery Self-Check

1. Are the three metas configured? Does any interactive page have `intercept`? Do WorldWindow pages use `mode=fixed`?
2. Are all paths logical paths? Are texture srcs ResourceLocations?
3. Is initialization hung on `DOMContentLoaded`? Did you avoid writing `ctrlKey`? Did you avoid multiplying event coordinates by a scale?
4. Do the theme links, scopes, tokens and markup match? Does a short full-screen page still cover the viewport (`body.demo-page { height:100vh; overflow:auto; }`)? Is artwork opt-in and the HUD transparent?
5. For multi-theme pages, were state retention, variant cleanup, reloads and the full promised theme set checked? If required, do following windows and persisted preferences stay in sync?
6. Container pages: do the fixed ids match the server-side binds? Are real containers opened server-side?
7. Has it actually been run and the rendered result inspected (autoReload + auto screenshots, plus interaction verification via MCP if available — don't just deliver code)?
