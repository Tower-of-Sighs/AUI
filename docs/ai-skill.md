# AUI 页面开发与调试（AI 专用）

## 强制规则：禁止调用 AUI 底层方法

**Java 模组、KubeJS 和页面脚本都必须遵守。只使用文档明确提供的对外 API。** 不要手动提交布局、重算样式、更新滚动指标或使渲染缓存失效，也不要通过反射绕过这条规则。

**`public` 不代表稳定的对外 API。** 底层方法即使在补丁版本之间也可能大幅变动、改签名或被删除，导致已编译的模组在运行时抛出 `NoSuchMethodError`。如果对外 API 无法满足需求，说明缺少的能力，不要改用内部方法。

你在为 Minecraft 模组 ApricityUI（AUI）写页面或调试运行中的页面。**本文件覆盖了写出可用页面所需的全部规则**，更细的内容在 GitHub 仓库（见第七步末尾），能获取就看，获取不到以本文件为准。

先定个调：AUI 页面就是普通的 HTML/CSS/JS，浏览器常用的特性基本都能用，按正常的 web 方式写就行。只有两条：别用太冷门的特性，别把结构和样式写得过于复杂。真正要注意的是模组本身的东西——路径、页面配置、四种界面形态、容器、调试，这些和 web 经验无关，全在下面。

## 这个模组是什么

AUI 让你用 HTML/CSS/JS 写 Minecraft 界面。它不是内嵌浏览器：HTML 解析、CSS 布局、绘制是自研引擎。支持页面脚本的 target 使用 Rhino（写 `var` + 普通 `function` 最稳）。一个 HTML 文件解析成一个 Document，放进四种宿主之一显示。

**先确认 loader 和 MC 版本**：页面脚本和 KubeJS 绑定不是所有 target 都提供。Forge 1.20.1、NeoForge 1.21.1 支持页面脚本和 `ApricityUI` KubeJS 绑定；NeoForge 26.1 支持页面脚本，但没有 KubeJS 绑定；Fabric 1.20.1、1.21.1、26.1 当前不执行页面脚本，也没有 KubeJS 绑定。页面脚本的运行时有 KubeJS 就用 KubeJS，只有 Rhino 就用独立 Rhino，两者都没有则跳过脚本（页面仍渲染）。无页面脚本时仍可渲染 HTML/CSS，但依赖 JS 的交互不会运行。完整矩阵见[总览](guide/overview#loader-与脚本支持)。

资源管理器、DevTools 和资源重载都有各自的 MC 按键操作，**默认均未绑定**。开始操作前先在 MC 控制设置里绑定它们；左 Alt 默认用于按住释放鼠标。下文按操作名称称呼这些按键。

## 第一步：你在什么环境？

### 环境 A：Java 模组开发（AUI 作为依赖库）

特征：你在模组工程里（有 build.gradle、Java 源码），AUI 是依赖。

- 统一入口 `com.sighs.apricityui.ApricityUI` 静态方法：`createDocument(path)`、`screen(path)`、`menu(player, path).bind(...)`、`createWorldWindow(path, pos, distance)`、`getDocument(path)`、`getDocumentByUUID(uuid)`；
- **禁止调用 `commitScrollMetricsFromLayout()`、`recomputeStyleSelf()` 及其重载。** 两个无参方法仅为兼容旧模组保留。修改类名或行内样式后由框架自动更新，读取尺寸用 `getBoundingClientRect()`，滚动用 `scrollTo()` / `scrollBy()`；
- **线程规则**：一切 DOM/宿主操作必须在客户端线程。异步回调（网络包、线程池）里先 `Minecraft.getInstance().execute(...)` 再碰页面，否则偶发崩溃；
- **空值约定**：`createDocument` 资源缺失返回 null，要判空；
- **刷新失效**：页面 refresh/重载会重建整个 DOM，旧 Element 引用、监听器全部失效，重新查询。

### 环境 B：整合包 / 服务器，用 KubeJS 写 UI

特征：你在实例目录或整合包仓库里，写 `kubejs/` 下的脚本。

- 在 Forge 1.20.1 和 NeoForge 1.21.1 上，全局对象 `ApricityUI` 注入 KJS，客户端脚本和服务端脚本的方法集**不互通**：客户端管界面（createDocument/screen/createWorldWindow），服务端管容器（menu）；其他 target 请先查上方兼容说明；
- **创建≠显示**：`createDocument(path)` 建出 Overlay 立即显示；`Document.createInWorld(path)` 单独调用什么都不显示；全屏界面要 `screen(path)`；容器必须服务端 `menu(...).bind(...)`。

## 第二步：路径规则

- 一切资源用**逻辑路径**：`screens/home.html`。不写 `assets/...` 前缀，不写磁盘路径；
- 页面文件实际放在 `<游戏目录>/apricity/` 下（如 `<游戏目录>/apricity/screens/home.html`），写完可触发「重载资源」让模组扫到；
- 页面内引用 CSS/图片/字体用相对路径（相对当前 HTML），`/` 开头表示逻辑资源根；
- 唯一例外：`<texture>` 的 src 是 MC ResourceLocation（`minecraft:textures/item/diamond.png`），不是逻辑路径。

## 第三步：页面 meta（每个页面必须配）

放在 `<head>` 里，只在页面创建和 refresh 时读取：

```html
<meta name="aui-viewport" content="mode=browser">
<meta name="aui-mouse-events" content="intercept">
```

- **aui-viewport**：`mode` 缺省为 `browser`（跟随窗口，Screen 首选）；`mode=fixed,width=N,height=N` 固定逻辑尺寸（**WorldWindow 必须用它**，否则默认 1920 宽，面板在世界里巨大无比）；`mode=gui` 跟随 MC GUI 缩放（兼容旧页面）。缩放参数 `zoom/min-zoom/max-zoom/zoom-step/user-scalable` 可选，其中 `user-scalable=false` 可禁用 Ctrl+滚轮/Ctrl+`+`/`-`/Ctrl+`0` 缩放；
- **aui-mouse-events**：写 `intercept` 页面才拦截鼠标。**页面有任何可交互元素就必须写**，否则点击落到游戏而不是页面；纯展示 Overlay 不写（让它穿透）；
- **aui-hyphen-break**（可选）：`content=none` 关闭 `-` 后的自动换行，适合编号、版本号等不希望被拆开的文本；缺省允许；
- **aui-preload**（可选）：加上 `<meta name="aui-preload">` 后，该页面会在游戏启动/资源重载扫描时预解析并预编译样式，首次打开更快；不加则首次打开时懒构建。

## 第四步：选宿主

同一份 HTML 四种宿主通用，区别在出现在哪、谁来开：

| 你要做什么 | 宿主 | 打开方式 | 要点 |
| --- | --- | --- | --- |
| 全屏界面：设置页、菜单 | Screen | KJS `ApricityUI.screen("screens/x.html")`；Java `Minecraft.getInstance().setScreen(new ApricityScreen(path))` | meta 按上面配 |
| HUD、常驻状态、通知 | Overlay | KJS/Java `ApricityUI.createDocument("overlays/x.html")` | 创建即显示；纯展示别配 intercept |
| 背包、机器——操作**真实物品** | 容器 Screen | **只能**服务端 `ApricityUI.menu(player, path).bind(...)` | 见第六步 |
| 世界里的显示屏、头顶标签 | WorldWindow | `ApricityUI.createWorldWindow("world/x.html", pos, 32)`（Java 第二参数是 Vec3） | 页面必须 `mode=fixed` 视口；创建即显示 |

WorldWindow 补充：`setRotation(Vec3)` 参数顺序是 `(pitch, yaw, roll)`（容易搞反）；`setFacing(true)` 面向玩家；`setFollow(true)` + `setFollowFactor(0.3)` 跟随视线（头顶标签用法）；构造参数的距离是交互射线距离，`setMaxDisplayDistance` 才是显示距离，别搞混。

**从游戏代码操作已打开的页面**：`ApricityUI.getDocument(path)` 返回**列表**（同路径可开多个实例）：

```javascript
var docs = ApricityUI.getDocument("screens/hello.html");
if (docs.length > 0) {
    docs[0].getElementById("status").textContent = "HP: 20";
}
```

要精确管某个实例：保存 `createDocument` 的返回对象，或 `getDocumentByUUID(uuid)`。

## 第五步：写页面

按正常 web 方式写，注意这几个模组特有的点：

**没有浏览器默认样式**：`h1` 和 `div` 长得一样，`button` 没有按钮外观。不要从零重画通用组件，优先引 Ore 或 Compixel 主题（见下），业务 CSS 只补布局和页面差异。

**初始化挂 DOMContentLoaded**：refresh 会重建页面，旧引用全部失效。初始化代码包进函数挂上去，每次重建重新执行：

```javascript
function init() {
    var btn = document.getElementById("ok");
    if (!btn) return;
    btn.addEventListener("click", function () { /* ... */ });
}
document.addEventListener("DOMContentLoaded", init);
```

**JS 环境的几个差异**：键盘修饰键是 `controlKey` 不是 `ctrlKey`；事件坐标已经是页面逻辑坐标，**不要乘**任何缩放系数；`fetch(url)` 只支持单参数 GET，`response.json()` 在 then 里同步调用；没有 WebGL/XHR/WebSocket/完整 Promise。DOM 查询修改、事件捕获冒泡、localStorage、Canvas 2D、定时器、ResizeObserver/IntersectionObserver/MutationObserver 这些都有。IntersectionObserver 按文档帧提交后的异步批次派发，支持 root/rootMargin/scrollMargin/threshold、trackVisibility 和 delay；不支持跨 Document/跨源观察，也不保证复杂合成场景的像素级遮挡结果。

**扩展元素**（标准标签之外的 MC 向标签，都是普通 DOM 元素，都必须给 CSS 宽高）：

| 需求 | 写法 | 要点 |
| --- | --- | --- |
| 游戏纹理 | `<texture src="minecraft:textures/item/diamond.png">` | src 是 ResourceLocation；采样按 `image-rendering`（默认平滑，像素风写 `pixelated`） |
| 图集帧动画 | `<sprite src="images/coin.png" steps="8" direction="right" duration="640ms" loop="infinite">` | src 是逻辑路径；direction 是图集排布方向 |
| 本地化文本 | `<translation>item.minecraft.diamond</translation>` | 跟随游戏语言；无参数插值 |
| 矢量图标 | `<svg viewBox="0 0 24 24"><path d="..." fill="currentColor"></path></svg>` | 支持基本形状和 path；无渐变/defs/transform |
| 脚本绘制 | `<canvas>` | 2D context，API 接近浏览器 |
| 主题切换 | `<theme-switcher></theme-switcher>` | 右下角悬浮按钮，可拖动，点开是内置主题清单（`/apricityui/theme/<name>/<name>.css`）；选中即换肤，换完派发冒泡的 `aui-theme-change`（`detail` 是主题 id）。按钮和清单复用当前主题的 `.icon-button` / `.menu`，所以外观跟随主题；写成成对标签——浏览器不认自闭合的自定义标签，会吞掉后面的内容 |

**Markdown**：需要把 Markdown 显示成页面时，直接用 `ApricityUI.renderMarkdown(md)` 渲染成 HTML 再赋给 `innerHTML`（Java 侧是 `com.sighs.apricityui.util.Markdown.render`），不要自己接第三方解析器。不可信内容用 `renderMarkdownSafe`，但它只转义少数容器标签，不是消毒器。AUI 没有标题/列表的默认样式，记得补 CSS。

### 主题引导：优先 Ore 或 Compixel

AUI 没有浏览器默认样式。**新页面不要从零画按钮、输入框、表格和弹窗，先选一套内置主题，再补业务布局。**主题只负责外观；Tab 切换、Modal 开关、提交、选中状态管理等行为仍由页面 JS/Java 实现。

#### 1. 先选主题

| 需求 | 推荐主题 | 作用域类 | 特点 |
| --- | --- | --- | --- |
| 新的深色游戏界面，默认选择 | `t17-compixel-dark` | `.t17-compixel-dark-theme` | CompixelUI 蓝灰深色、蓝色主操作、完整核心组件 |
| 新的浅色游戏界面，默认选择 | `t18-compixel-light` | `.t18-compixel-light-theme` | CompixelUI 浅灰表面、绿色主操作、完整核心组件 |
| 经典 MC 深色、绿紫金强调，或维护已有 Ore 页面 | `ore` | `.ore-theme` | 稳定 Ore 组件体系、独立 `--ore-*` token、自带 Ore 字体 |
| 需要经典 Ore 外观并参与编号主题切换 | `t01-ore` | `.t01-ore-theme` | 核心 token 契约版 Ore；使用前先读其实际源码 |

Compixel 两套是平级基主题，不是互相 import 的变体。**它们不打包外部字体，正文、标题、表单和代码统一优先使用系统微软雅黑**，以 Noto Sans SC / PingFang SC 回退；不要重新引入 Compixel.ttf。Ore 经典主题则保留自己的 Ore 字体与许可证，两者不要混淆。

如果页面要求以后在 dark/light 或其他编号主题间一键换肤，优先使用 Compixel 或其他符合核心契约的 `t*` 主题，并只写核心类与通用 `--*` token。经典 `ore` 使用另一套 `--ore-*` token，且不参与内置编号主题清单，不应假设它与 Compixel 可以只靠换类无损互换。

#### 2. 使用前读取真实资料

不要只凭类名猜 DOM、token 或状态。先读本地完整文件；不在 AUI 仓库时，再读在线完整文件。读取失败就使用已经确认的最小模板，不要发明类名。

**Ore 经典主题：**

- 文档：`docs/guide/ore-theme.md`
- 源码：`common/src/main/resources/assets/apricityui/apricity/apricityui/theme/ore/ore.css`
- 完整示例：`common/src/main/resources/assets/apricityui/apricity/apricityui/theme/ore/example.html`
- 在线文档：[ore-theme.md](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/refs/heads/snow/docs/guide/ore-theme.md)
- 在线源码：[ore.css](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/refs/heads/snow/common/src/main/resources/assets/apricityui/apricity/apricityui/theme/ore/ore.css)
- 在线示例：[example.html](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/refs/heads/snow/common/src/main/resources/assets/apricityui/apricity/apricityui/theme/ore/example.html)

**Compixel dark / light：**

- 本地目录：`common/src/main/resources/assets/apricityui/apricity/apricityui/theme/t17-compixel-dark/` 和 `t18-compixel-light/`
- 每套必须读：对应的 `<主题名>.css` 与 `SKILL.md`
- 共用组件示例：`common/src/main/resources/assets/apricityui/apricity/apricityui/theme/t00-example.html`
- 核心契约：`common/src/main/resources/assets/apricityui/apricity/apricityui/theme/theme-spec.md`
- 在线文件按同一仓库路径读取，例如 [dark CSS](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/refs/heads/snow/common/src/main/resources/assets/apricityui/apricity/apricityui/theme/t17-compixel-dark/t17-compixel-dark.css)、[dark SKILL](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/refs/heads/snow/common/src/main/resources/assets/apricityui/apricity/apricityui/theme/t17-compixel-dark/SKILL.md)、[light CSS](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/refs/heads/snow/common/src/main/resources/assets/apricityui/apricity/apricityui/theme/t18-compixel-light/t18-compixel-light.css)、[light SKILL](https://raw.githubusercontent.com/Tower-of-Sighs/AUI/refs/heads/snow/common/src/main/resources/assets/apricityui/apricity/apricityui/theme/t18-compixel-light/SKILL.md)。

读取重点是：根作用域、背景是否由主题绘制、token 前缀、组件最小 DOM、状态钩子、禁用优先级、焦点、响应式和引擎不支持的 CSS。业务样式表在主题之后引入，只覆写确有必要的页面差异。

#### 3. 最小接入模板

**Ore 经典：**

```html
<link rel="stylesheet" data-theme-css href="/apricityui/theme/ore/ore.css">
<body class="ore-theme" style="background-color: var(--ore-canvas)">
```

**Compixel dark：**

```html
<link rel="stylesheet" data-theme-css href="/apricityui/theme/t17-compixel-dark/t17-compixel-dark.css">
<body class="t17-compixel-dark-theme" style="background-color: var(--canvas)">
```

**Compixel light：**

```html
<link rel="stylesheet" data-theme-css href="/apricityui/theme/t18-compixel-light/t18-compixel-light.css">
<body class="t18-compixel-light-theme" style="background-color: var(--canvas)">
```

`data-theme-css` 是换肤器识别和替换样式表的约定，建议保留。路径开头的 `/` 是 AUI 逻辑资源根，不是磁盘根。一个文档默认只启用一套主题；不要把 dark、light、Ore 的样式表同时挂着碰运气。

#### 4. 背景与四种宿主

- **Screen / 容器 Screen**：显式铺主题画布。Compixel 用 `background-color: var(--canvas)`，Ore 用 `var(--ore-canvas)`；需要满屏时页面另写 `min-height:100vh`。
- **WorldWindow**：同样按需铺底，并且必须配置 `mode=fixed` 视口。
- **透明 Overlay / HUD**：不要给页面铺画布。Compixel 根块不画背景，可直接只挂作用域类；经典 Ore 根规则会画深色背景，必须先检查并针对宿主处理，不能原样套用后声称透明。
- 主题作用域挂在 `body` 或明确的根容器上。作用域之外的元素不受主题保护，不要在 `body` 外再混用一套全局组件样式。

#### 5. 组件与 token 的正确用法

通用类名包括 `.button`、`.card`、`.form-input`、`.table`、`.badge`、`.alert`、`.tabs`、`.modal`、`.dropdown` 等，但**类名相同不代表不同主题的最小 DOM 完全相同**。以所选主题源码为准。

Ore 经典使用 `--ore-*`，例如 `--ore-green`、`--ore-surface`、`--ore-space-3`；Compixel 与核心契约主题使用无前缀通用 token，例如 `--primary` / `--green`、`--surface`、`--space-3`。业务 CSS 必须引用当前体系的 token，不要把 `--ore-*` 写进 Compixel 页面，也不要写死主题色。

Ore 经典的进度条是 `.progress > .progress-bar`，滑杆有实际子元素；Compixel 使用 `--value` 驱动自绘填充和滑块：

```html
<div class="slider" style="--value:40%"></div>
<div class="progress" style="--value:82%">
  <span class="progress-label">82%</span>
</div>
```

Compixel 的表格使用真实 `<table>`，列数由 `th/td` 决定，保留 `.table-wrap` 横向滚动；不要再用行级 Flex/Grid 模拟表格，也不要给旧 Ore 页面套一个“固定四列”的假设。原生 `.choice input` 保留原生交互，只由主题设置尺寸和 `accent-color`；需要完整像素外观时使用 `.checkbox`、`.radio`、`.slider`、`.dropdown` 组件。

常用组件速查仅作为索引：`.button button-primary/-secondary/-tertiary/-danger`、`.card` + `.card-header/-body/-footer`、`.form-group/.form-label/.form-input`、`.table-wrap > .table`、`.badge`、`.alert`、`.container`、`.stack/.cluster`、`.text-center/.text-muted`、`.mt-1..4`。具体变体、尺寸和子元素仍查源码。

#### 6. 状态和行为

核心主题统一支持属性态与类名态：选中用 `.on` / `.active` / `.selected` 或对应 `aria-*` / `data-state`，展开用 `.open` / `.show` / `[data-state="open"]` / `[aria-expanded="true"]`，禁用用 `[disabled]` / `.disabled` / `[aria-disabled="true"]`，加载按钮用 `[data-state="loading"]`。具体组件支持哪些组合以源码为准。

- 状态变化要同步更新真实属性或类，不能只改文字颜色。
- 禁用应压过 hover/active；自定义覆写不能只改默认态。
- 键盘焦点使用主题 `outline`，不要写 `outline:none`。
- 主题不会自动实现 Tab、Modal、Dropdown 的业务逻辑。自己写事件，刷新后重新初始化。
- 动态设置滑杆/进度时，Compixel 更新 `--value`；Ore 经典按其实际子元素更新宽度或位置。

#### 7. 运行时换肤

页面需要用户换主题时加入成对标签：

```html
<theme-switcher></theme-switcher>
```

切换器扫描 `/apricityui/theme/` 下 `t` 开头且存在 `<id>/<id>.css` 的目录；经典 `ore` 不在该编号清单中。换肤会替换 `data-theme-css` 样式表及旧作用域类，完成后派发冒泡事件：

```javascript
document.addEventListener("aui-theme-change", function (event) {
    console.log("theme: " + event.detail);
});
```

换肤不重建业务 DOM，但页面自己的状态同步、持久化和依赖特定主题的扩展样式仍要自己处理。只使用核心类和 token 的页面最适合跨主题切换；主题私有类不保证兼容。不要假设换肤会替你重新执行初始化或保存用户选择。

#### 8. 定制现有主题或新增主题

**只调整当前页面**：新增页面 CSS，在主题后加载；覆写作用域内的 token 或布局，不直接改内置主题文件。需要改组件默认色时，同时检查 hover、active、focus、disabled 和内部伪元素。

**做可复用的新主题**：完整阅读 `theme/theme-spec.md`，遵循：

1. 目录与入口为 `apricityui/theme/<name>/<name>.css`；需要被切换器自动发现时，名称用 `t` 开头的合法小写 kebab-case。
2. 每条选择器以 `.<name>-theme` 为作用域，`@media` 内也一样。
3. 主题根块不铺页面背景；由页面使用 `var(--canvas)`。透明 HUD 不能被强制铺底。
4. 实现核心 token、组件最小 DOM 和等价状态钩子；新 token 使用通用语义名，不加主题前缀。
5. 先 token 化再换色，不按 hex 全局替换。深色、浅色、语义容器和容器文字必须成组设计。
6. 禁用不是简单 opacity；焦点、箭头、勾、加载标记、长列表滚动和窄屏布局都要覆盖。
7. 普通资源目录扫描不需要 Java 注册。仓库内置主题还需按现有模式补 `t00-example.html`、扫描失败兜底清单和相关测试；不要给平级主题乱加 `baseScope`。

#### 9. 主题验收与排障

至少在游戏内打开真实页面，检查 1440 / 390 / 320 或对应窗口尺寸；有自动截图就逐张看，有 MCP 就实际操作。覆盖按钮、输入、开关、复选、滑杆、进度、表格、下拉、Tooltip、Modal、Toast、树与槽位，确认 focus、disabled、active、open 状态不是只写了默认外观。

- **完全没样式**：检查 link 逻辑路径、根作用域类、资源重载和 `[AUI CSS]` 日志。
- **有颜色但字体不对**：Compixel 当前应使用微软雅黑，不需要字体文件；Ore 经典则检查其自带字体资源与日志，不要混用排查方法。
- **切换后串色/旧皮肤残留**：确认只保留当前主题作用域，样式表带 `data-theme-css`，业务 CSS 没有裸全局组件选择器。
- **按钮点了没反应、Modal 不关闭**：这是页面行为未实现，不是换主题能解决的问题。
- **Overlay 把游戏画面盖住**：移除页面画布背景，并检查经典 Ore 等主题根规则是否自行铺底。
- **表格错位或窄屏溢出**：恢复真实 table 布局，保留 `.table-wrap` 滚动，不强行固定列数。

仓库内可用 `apricityui/theme/t00-example.html` 检查核心组件，用 Ore 自己的 `example.html` 检查经典主题；交付业务页面前仍必须打开业务页面本身验证。

## 第六步：容器页面（真实物品）

HTML 声明结构，服务端绑定数据源，两边缺一不可：

```html
<container id="saved_data" bind="saved_data" primary="true" size="9"></container>
<container id="player" bind="player" layout="preset:player"></container>
```

**固定容器 id**（最容易踩的坑）：

| 服务端绑定方法 | HTML 必须用的 id |
| --- | --- |
| `player()` | `player` |
| `saveddata(name, cap)` | `saved_data` |
| `blockEntity(pos)` | `block_entity` |
| `entity(id)` | `entity` |

id 对不上 → 槽位全部退化成展示槽位。`saveddata("machine_data", 9)` 的第一个参数是服务端数据名，不是 HTML 的 id。

规则：

- 带 `bind` 和 `size` 的空容器自动生成槽位；`bind="player"` 自动 36 格，`layout="preset:player"` 排成原版背包样式；
- 手写 `<slot slot-index="N">` 时 N 是容器内本地索引；槽位过滤使用 `.slot("selector")` 的现有 CSS selector，可按 `#fuel`、`slot.fuel` 或 `slot[slot-index="N"]` 定位，不要求 id；自动生成、repeat 和隐式索引槽位同样可被 selector 命中；
- UI-only 打开（`screen(path)`）的槽位全是展示型，**真实容器必须服务端 `menu(player, path).bind(b -> b.blockEntity(pos).player())` 打开**；
- shift-click 方向由服务端绑定顺序决定（第一个非玩家绑定是 primary），HTML 的 `primary="true"` 改不了；
- 非玩家绑定后用 `.slot("slot.fuel").filter(FilterUtil)` 按现有 CSS selector 限制匹配槽位的放入资格；也可用 `#fuel` 或 `slot[slot-index="0"]`，不要求 HTML id。`player()` 后没有 `slot(...)` 或过滤 API。`FilterUtil` 可用 `ANY`、`NONE`、`EMPTY`、`item`、`tag`、`custom`、`allOf`、`anyOf`、`not`，以及 `and` / `or` / `negate` 组合。过滤只影响本次菜单的插入路径，仍服从底层库存限制；
- `<recipe type="crafting_shaped">minecraft:iron_ingot</recipe>` 按产物物品 ID 和类型生成配方预览；多个匹配配方每秒轮播，悬停暂停，纯展示不占槽位。物品表达式和支持的配方类型见[MC 物品与配方元素](guide/mc-elements)。

## 第七步：调试（重点：模组为 AI 调试准备的功能）

### 内置能力（装好模组就有，优先用这套）

AUI 给"AI 在外面、游戏在跑"的场景内置了一套闭环：**改文件 → 自动重载 → 自动截图 → 看日志**。两个开关都在 `config/apricityui-client.toml` 的 `[debug]` 下：

```toml
[debug]
autoReload = true         # 监听文件变化，自动热重载
aiAutoScreenshot = true   # 每秒自动截图
```

**文件热重载（autoReload）**：开启后模组持续监听资源目录下的 `.html/.css/.js` 文件，保存即生效，不用手动触发「重载资源」。重载是精确到页面的：改 CSS 只给引用了它的页面重挂样式（`@import` 链上游也算），**DOM 和 JS 状态完整保留**——调样式不会丢页面现场；改 HTML/JS 只刷新对应的页面；新建 HTML 只注册模板、不动任何页面；改没被任何打开页面引用的文件则完全不动。这就是 AI 的开发循环：直接改 `<游戏目录>/apricity/` 下的页面文件，改动自动生效，然后截图验证。

**自动截图（aiAutoScreenshot）**：开启后**每秒自动截一张游戏画面**，写到 `<游戏目录>/screenshots/aui/`（只保留最新 20 张）。你直接读目录里最新的 PNG 就能看到页面实际渲染效果——布局对不对、样式生没生效、报错长什么样，不用让用户描述。

**日志**：脚本报错、CSS 解析问题都在 `logs/latest.log`，搜 `[AUI JS]`/`[AUI CSS]`/`[AUI HTML]` 前缀，报错带资源路径。

这三样不需要任何外部工具，是调试的 baseline。

### MCP 直连运行中的页面（外部工具，能获取就用，获取不到就算了）

模组内置了调试服务（`[debug] remoteDebug = true`，本机 `ws://127.0.0.1:25321/apricity`，连接凭据写在 `run/apricity/debug.json`——**别提交别分享**），但**连它的客户端工具不随模组分发**，在 GitHub 仓库 [Tower-of-Sighs/AUI](https://github.com/Tower-of-Sighs/AUI) 的 `tools/` 目录里：

- 你就在这个仓库的克隆里工作（本地有 `tools/`）→ 直接用；
- 不在 → 尝试从 GitHub 获取（raw 文件形如 `https://raw.githubusercontent.com/Tower-of-Sighs/AUI/snow/tools/apricity-mcp/server.mjs`，需要 Node 20+ 并 `npm install`）；
- **获取不到就放弃这条路**——内置三件套已经覆盖"看渲染结果、看报错、改文件验证"，需要点按钮之类的交互验证时，让用户绑定并打开 DevTools 代为操作。

能用时，两种方式接：

1. **MCP 桥** `tools/apricity-mcp/server.mjs`，配进 MCP 客户端（env 指向 debug.json），工具：`apricity_documents`（列 Document 拿 targetId）、`apricity_snapshot`（DOM 树）、`apricity_query`/`apricity_inspect`（查元素）、`apricity_wait_for`（等元素）、`apricity_hover/click/fill`（模拟输入）；
2. **Node 客户端** `tools/apricity-debug-client.mjs`：`connect()` 默认读 debug.json，`documents()` → `attach(targetId)` → `page.locator("#save").click()`。

**调试纪律**（只在接上调试服务后适用）：

- targetId 页面重载/重建后失效——autoReload 每次触发后 targetId 就变了，**先重新 `documents()` 再操作**，别写死；
- 协议**没有 evaluate**，不能执行任意 JS。验证逻辑的办法：改页面加 console 输出（配合热重载立刻生效），或用 inspect/query 观察 DOM 结果；
- click 要求元素可见、有尺寸、中心点没被遮挡；fill 只作用于可编辑 input/textarea；
- 页面没开就调不到——先让用户打开页面（或给出打开代码）再调试。

### 典型 AI 调试流程

1. 确认 `autoReload` 和 `aiAutoScreenshot` 开了；
2. 改页面文件 → 自动重载生效；
3. 读 `screenshots/aui/` 最新截图，看渲染结果；
4. 报错看 `logs/latest.log`；
5. 有 MCP 就用它查 DOM、模拟操作做交互验证；没有就让用户绑定并打开 DevTools 帮你看——它的 DOM 树、拾取模式（点页面元素定位到树）、Inspector 的匹配 CSS 规则列表（哪条生效、被谁覆盖、来自哪个文件）和控制台（脚本输出与报错）能覆盖大部分排查，你告诉用户看什么、把结果转述给你。

### 详细文档也在 GitHub

更细的内容（完整模组 API、CSS 支持度清单、扩展元素属性表、各宿主的完整参数等）在同一个 GitHub 仓库的 `docs/` 目录。**能访问 GitHub 就拉对应的专题文档看，访问不到就以本文件为准**——本文件覆盖了写出可用页面所需的全部规则。

## 交付前自查

1. 三个 meta 配了？有交互的页面 `intercept` 了？WorldWindow 页面是 `mode=fixed`？
2. 路径全是逻辑路径？texture 的 src 是 ResourceLocation？
3. 初始化挂在 `DOMContentLoaded`？没写 `ctrlKey`？没给事件坐标乘缩放？
4. 使用了 Ore 或 Compixel 而不是从零重画组件？link、作用域类、token 前缀和组件 DOM 是否属于同一套主题？
5. Screen 铺了正确的画布 token？透明 Overlay 没被主题根背景遮住？Compixel 没有重新引入大字体？
6. 换肤页面只依赖核心类/通用 token，`data-theme-css` 和 `aui-theme-change` 处理正确？Tab、Modal、Dropdown 等行为是否已由页面实现？
7. 容器页面：固定 id 和服务端绑定对得上？真实容器走服务端打开？
8. 实际跑过、看过渲染结果了吗（autoReload + 自动截图，有 MCP 就做交互验证，别只交付代码）？
