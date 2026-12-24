# AUI 到 AL 的布局引擎分离审计

**行内换行和独立绘制已分开。** 给普通行内文字切换背景、阴影或透明度时，后面的文字保持原位。Flex 参考页漏传对齐方式的问题也已修复，仓库原有的浏览器回放基准通过。下一项是核对滚动快速平移。

2026-12-23 的调研最初对照了 AUI `77ac9fd2` 和 ApricityLayout（AL）`4e0aadc`。2026-12-24 的行内布局与回放修复基于 AUI `7cf4316a` 和 AL `904716c`。默认的[依赖版本](../gradle.properties#L9)仍为 `0.5.0`，验证本文改动需通过[本地组合构建](../common/settings.gradle#L19)启用 `-PuseLocalApricityLayout=true`。

## 建议实施顺序

| 顺序 | 工作 | 依据与完成标准 |
| --- | --- | --- |
| 已完成 | 统一独立树与绑定树的尺寸规则 | 盒模型决定最小和最大尺寸的范围。两种接入方式共用 Flex 收缩算法，已有 17 项自动对照测试。 |
| 已完成 | 分开行内换行和独立绘制 | AL 给出每行覆盖的范围。AUI 逐行绘制和命中，切换外观时断行、基线、后缀和选区保持稳定。 |
| 3 | 核对滚动快速平移 | 代码里有两处祖先位移判断。先比较同一时刻的位置、盒区域与命中结果，确认差异再改。 |
| 4 | 评估限行范围，复用已有盒区域 | 分清完整文本、限行和视口裁剪。调试器直接读取布局盒，避免反推尺寸。 |
| 可选 | 抽取锚点浮层放置 | 多个控件确实能共享规则时再提取。修正提示框估宽可单独做。 |

**分工原则**　AUI 负责把 CSS、DOM、翻译和控件状态转换为布局输入，并提供字体和资源度量。AL 根据这些输入计算盒子、行、片段、基线、位置和滚动范围。绘制、屏幕投影、输入事件和缓存提交留在 AUI。AL 的 Java 8 公共接口应能在没有 Minecraft、DOM 和渲染器的程序里使用。

## 常见布局库如何分工

本次对照了五个组件布局库和四个处理文字、滚动或浮层的专项接口。表中链接为项目文档或源码。右栏是结合本仓库提出的建议。本次未引入外部依赖，也未比较运行速度。

### 组件布局与宿主接入

| 项目 | 对外提供的能力 | 对 AL 和 AUI 的启发 |
| --- | --- | --- |
| [Taffy](https://docs.rs/taffy/0.17.0/taffy/) | 可用内置 `TaffyTree` 管理节点和缓存，也能让已有的树实现 `LayoutPartialTree` 等接口，直接调用块、Flex、Grid 算法。像素取整有独立步骤。 | 与 AL 的两种用法最接近。把“谁保管树”和“尺寸怎么算”分开测试。保留小数布局值，显示时再按设备比例处理。 |
| Yoga 的[外部测量](https://www.yogalayout.dev/docs/advanced/external-layout-systems)与[增量布局](https://www.yogalayout.dev/docs/advanced/incremental-layout) | 测量没有子节点的组件时，传入的可用空间已扣除边框和内边距。约束分为固定、最多和不限定。分别标记输入变化和布局结果更新，`HasNewLayout` 可帮助宿主跳过子树。 | 明确测量宽度包含哪些部分。控件提供内容的自然尺寸，绘制读取最终分配的尺寸。先统计重测和提交次数，再决定是否需要逐节点的变化提示。 |
| [MigLayout · ComponentWrapper](https://github.com/mikaelgrev/miglayout/blob/master/core/src/main/java/net/miginfocom/layout/ComponentWrapper.java#L144-L195) | Java 组件可按给定宽度报告首选高度，也可根据宽高报告基线。布局器另行设置最终边界。 | AUI 提供控件字体、图标和装饰的尺寸。已知宽度后重新算高度时，优先用 AL 已有的测量入口，避免控件再写一套换行。 |
| [AndroidX ConstraintLayout Core · BasicMeasure](https://github.com/androidx/constraintlayout/blob/main/constraintlayout/core/src/main/java/androidx/constraintlayout/core/widgets/analyzer/BasicMeasure.java#L376-L438) | `Measurer` 回传宽高和基线。指定尺寸复测后，宽高或基线变化可以触发再次求解。 | 重点测试滚动条挤窄内容、文字增行、容器变高时，最后发布的尺寸和基线是否一致。AL 已有分步计算机制，无需为此新增约束求解器。 |
| [Clay](https://github.com/nicbarker/clay#lifecycle-for-public-functions) | 应用提供文字测量函数。逐帧声明布局后，Clay 可以输出有序的绘制命令。 | 借鉴字体测量与排版分工。AUI 已有绘制列表和跨帧缓存，AL 保持输出几何，颜色、图层和游戏渲染留在 AUI。 |

### 文字、滚动和浮层的专项参考

| 项目 | 重点接口 | 在本仓库的用法 |
| --- | --- | --- |
| [Parley](https://docs.rs/parley/0.14.0/parley/layout/enum.PositionedLayoutItem.html) | 排好位置的项目区分字形段和行内对象。 | AL 同时记录文字、图片和外层 `span` 在每行占用的范围。有背景的文字也能与前后内容共享一行。 |
| [Jetpack Compose](https://developer.android.com/reference/kotlin/androidx/compose/ui/text/TextLayoutResult) | `getLineEnd(lineIndex, visibleEnd)` 区分逻辑行尾和可见行尾，还能按偏移或纵坐标查行。 | 保留完整来源范围，单独表达显示终点。选区复制、键盘导航与鼠标点击可以采用不同的可见性规则。 |
| [Flutter · SliverGeometry](https://api.flutter.dev/flutter/rendering/SliverGeometry-class.html) | 分开报告可滚动总长度、布局占位、当前绘制范围和可命中范围。 | 不用当前屏幕上看得到的矩形反推整个内容长度。AL 提供布局与滚动数据，AUI 对显示和命中应用裁剪。 |
| [Floating UI](https://floating-ui.com/docs/computeposition) | 锚点放置可组合间距、换边、平移和可用尺寸计算，也能选取跨行锚点的某个矩形。 | 先测出浮层尺寸，统一坐标，再按控件偏好放置。焦点、开关、刷新时机仍由控件处理。 |

## 本地对照发现

### 1. 已完成，统一独立树与绑定树的尺寸规则

[LayoutSizingParityTest](../common/src/test/java/com/sighs/apricityui/layout/LayoutSizingParityTest.java#L45) 在 AUI 文档上查询绑定节点，再复用这些节点的 `LayoutStyle` 建立独立 AL 树。下表对照 100 × 80 容器内的结果，单位为布局像素。Chromium 一列沿用调研时的浏览器实测数据。

| 样例 | 修正前的 AUI | 修正后的 AUI 和独立 AL | Chromium |
| --- | ---: | ---: | ---: |
| 内容盒限宽，外框宽 / 内容宽 | 15 / 11 | **19 / 15** | 19 / 15 |
| 边框盒限宽，外框宽 / 内容宽 | 15 / 11 | 15 / 11 | 15 / 11 |
| 纵向 Flex，起始高度 120，收缩后的高度 | 120 | **80** | 80 |
| 纵向 Flex，起始高度 60，布局后的高度 | 60 | 60 | 60 |

- **最小和最大尺寸**　宽 50、最大宽 15、左右内边距各 2、无边框时，`content-box` 允许外框宽到 19，`border-box` 则把外框限制到 15。[Sizing](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/Sizing.java#L415)、[浮动避让](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/block/NormalFlow.java#L778)、[表格行高](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/table/TableLayout.java#L228) 和 [Flex 分配](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/flex/FlexLayout.java#L1003) 统一按盒模型处理边框与内边距。滚动条预留空间在算可用内容尺寸时另扣一次。
- **纵向 Flex**　一个可收缩的块项目含 10 × 10 的子块，`flex-basis` 为 120 时可以缩进高度为 80 的容器。[自动最小尺寸](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/flex/FlexLayout.java#L1026) 由内容及样式决定。若子块高 100，自动下限会保护内容，明确指定 `min-height: 0` 可让项目缩到 80。多余空间如何分给相邻项目见 [FlexMinMaxDistributionTest](../common/src/test/java/com/sighs/apricityui/webapi/FlexMinMaxDistributionTest.java)。
- **子元素百分比**　[提前测量父级](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/Sizing.java#L795) 和最终布局按相同规则扣除内边距。父级内容高度限制为 20、上下内边距各 2 时，高度为 100% 的子元素也得到 20。由宽高比推导高度的情况同样有[回归测试](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/RetainedLayoutTest.java#L702)。
- **接入注意事项**　需要限制外框的控件应明确传入 `border-box`，如[右键菜单](../common/src/main/java/com/sighs/apricityui/ui/ContextMenu.java#L29)。允许内容缩小的面板可明确设置最小高度，如[弹窗内容区](../common/src/main/java/com/sighs/apricityui/ui/DialogWindow.java#L107)。继续由 AUI 解析这些样式，AL 无需根据宿主类型猜测尺寸含义。

**尺寸修改时的验证结果**　AL 的 260 项测试、AUI 公共模块的 1547 项测试和 NeoForge 1.21.1 的 1576 项测试全部通过。使用本地 AL 构建的 3 个 NeoForge、4 个 Forge 和 3 个 Fabric 目标均通过，每个目标都运行了 17 项尺寸对照测试。当时记录的 Flex 参考页偏差已在本轮修复。

### 2. 已完成，分开行内换行和独立绘制

**前后对照**　在宽 72、字号 12、行高 16 的块中放入 `aa <span>abc def ghi jkl</span><span>z</span>`，只改中间一段的外观。原先 AUI 会把带背景或透明度的文字当成整体对象放入父行，导致后缀 `z` 跑到下一行的行首。修复后三种样式的末行都是 `jklz`。

| 中间文字的样式 | 修复前的 AUI | 修复后的 AUI | 调研时的 Chromium |
| --- | ---: | ---: | ---: |
| 无额外装饰 | (22.67, 32) | (22.67, 32) | (12.67, 17) |
| 红色背景 | (0, 32) | **(22.67, 32)** | (12.67, 17) |
| 透明度 0.6 | (0, 32) | **(22.67, 32)** | (12.67, 17) |

两边的字体度量和位置查询方式不同，表里只比较同一列在切换样式前后的变化。AUI 读 `Position.getOffset`，Chromium 读后缀相对父框的 `getBoundingClientRect()`。浏览器里中间文字三次都占两个分行矩形。

- **AL 计算每行范围**　[NormalFlow](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/block/NormalFlow.java#L195) 判断哪些普通行内元素共享祖先的水平排版。[InlineSpan](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/block/InlineSpan.java) 记录嵌套元素在每行的边框矩形、内容原点和片段索引，通过 [LineBox.inlineBoxes()](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/LineBox.java) 提供给宿主。首尾的水平边距、边框与内边距参与占宽，上下边框与内边距扩展绘制区域。图片、控件、`inline-block`、独立定位元素和直接 Flex/Grid 项保留各自的布局。
- **AUI 决定谁画文字**　[LayoutSource](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/host/LayoutSource.java) 移除了 `atomicInline()`，绑定宿主用 `hasInlineChildren()` 判断有无子内容。[Drawer](../common/src/main/java/com/sighs/apricityui/render/Drawer.java) 根据当前外观选择绘制层。[TextFlowGeometry](../common/src/main/java/com/sighs/apricityui/layout/TextFlowGeometry.java) 复用父行基线、字符停靠点和限行结果。每个文字片段只画一次，富文本光标与对象选框画在子层之上。
- **按实际行点击**　[Rect](../common/src/main/java/com/sighs/apricityui/render/Rect.java) 和 [HitTestCache](../common/src/main/java/com/sighs/apricityui/render/HitTestCache.java) 使用同一组逐行矩形。多行的外接框仍用于整体定位，短行末尾的空白不会命中该元素。滚动和视觉变换由 AUI 处理。
- **回归测试**　[InlineLayoutTest](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/layout/inline/InlineLayoutTest.java) 覆盖浮动、嵌套、从右到左的首尾边缘及折叠空格。[NormalFlowInlineTest](../common/src/test/java/com/sighs/apricityui/webapi/NormalFlowInlineTest.java) 对照断行、基线和后缀。[绘制测试](../common/src/test/java/com/sighs/apricityui/webapi/TextSelectionRenderEdgeTest.java) 记录实际的文字调用与绘制顶点，[命中测试](../common/src/test/java/com/sighs/apricityui/event/InlineFragmentHitTest.java) 检查跨行拖选、变换及滚动后点击，[富文本测试](../common/src/test/java/com/sighs/apricityui/webapi/RichTextObjectTest.java) 检查图片占位、重叠点击与光标顺序。

**本轮验证**　AL 的 272 项、AUI 公共模块的 1558 项和 NeoForge 1.21.1 的 1587 项测试全部通过。3 个 NeoForge、3 个 Fabric 和 4 个 Forge 目标均构建成功。每个目标都运行了同一组 120 项重点测试，普通版与精简版包内均包含本地 AL 新接口。绘制和鼠标操作通过自动化测试验证，未启动游戏实测。

## 仍需核对的边界

### 3. 滚动快速平移与完整布局

- **已有两种优化**　独立树在只有滚动偏移变化时，通过 [TreeState.updateOrigins](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/tree/TreeState.java#L290) 更新位置并复用尺寸。AUI 绑定树由 [Document](../common/src/main/java/com/sighs/apricityui/init/Document.java#L1019) 收集位移，再由 [LayoutCommit](../common/src/main/java/com/sighs/apricityui/layout/LayoutCommit.java#L420) 平移已提交的矩形。粘性元素及其后代会重新提交，其他几何依赖有变化也会退回完整计算。
- **可能重复的规则**　[accumulateShift](../common/src/main/java/com/sighs/apricityui/layout/LayoutCommit.java#L471) 和 AL 的 [Positioning.forRender](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/positioned/Positioning.java#L82) 都判断绝对定位、固定定位和视口滚动经过哪些祖先。先对照结果。若有差异，优先复用 AL 已有原点计算，AUI 保留帧调度、变换、命中缓存与提交。
- **比较同一位置**　滚动后，先记录有效的已提交 [Rect](../common/src/main/java/com/sighs/apricityui/render/Rect.java#L210)。其 `position` 与调用 AL `renderOrigin()` 的 [Position.forRender](../common/src/main/java/com/sighs/apricityui/layout/Position.java#L35) 都在本元素外边距之前。再把 `rect.layout().borderBox()` 与 `AuiLayoutBridge.resolve(element).borderBox()` 比较。避免拿平移前的 [getLayout 快照](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/LayoutTree.java#L114) 或变换后的屏幕外接框作基准。
- **现有覆盖与缺口**　[ScrollCommitTest](../common/src/test/java/com/sighs/apricityui/layout/ScrollCommitTest.java#L106) 已验证绝对定位后代跳过静态滚动祖先。[BrowserScrollGeometryTest](../common/src/test/java/com/sighs/apricityui/layout/BrowserScrollGeometryTest.java#L88) 已分别用浏览器样例核对 AUI 和独立 AL。建议在同一帧同时滚动内外两层，对比水平小数位移、负外边距、固定子树和根视口。复用现有粘性吸附与释放样例，补上快速平移和完整计算的直接对照。检查两轴位置、命中、局部文字行不变，以及纯滚动时的测量次数。

### 4. 文字限行、盒区域与像素取整

- **限行**　AL 的 [InlineContent](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/InlineContent.java#L120) 限制测量高度，完整行仍可查询。[TextFlowGeometry](../common/src/main/java/com/sighs/apricityui/layout/TextFlowGeometry.java#L44) 按行序号生成可绘制内容，[TextMetrics](../common/src/main/java/com/sighs/apricityui/util/TextMetrics.java) 处理省略号。先测混合行高、同一高度有多个 Flex/Grid 文字项、末片段为图片的场景。需要时让 AL 标出限行边界，视口裁剪和省略标记留在 AUI。不能靠总高度除以固定行高推算。
- **复制与命中**　保留 [FlexDirectTextWrapTest](../common/src/test/java/com/sighs/apricityui/webapi/FlexDirectTextWrapTest.java#L50) 和 [RichTextSelectionTest](../common/src/test/java/com/sighs/apricityui/webapi/RichTextSelectionTest.java#L83) 的区分。鼠标按实际显示内容命中，键盘、复制和滚动可使用完整内容。再用 `BrowserTextWrappingTest` 和 `AbsoluteTextShrinkToFitTest` 检查限宽行为。
- **调试器**　[DevToolsController](../common/src/main/java/com/sighs/apricityui/dev/devtools/DevToolsController.java#L1454) 从视觉外接框扣边框和内边距，可能漏掉滚动条预留空间，也难以还原缩放前的位置。优先读取有效 `Rect.layout()` 的 [LayoutResult](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/geometry/LayoutResult.java#L21)。`paddingBox` 包含预留空间，`clientBox` 扣除预留，`contentBox` 再扣内边距。由 AUI 投影各盒的角并绘制高亮。
- **滚动条**　[ScrollModel](../common/src/main/java/com/sighs/apricityui/behavior/ScrollModel.java#L318) 已读取 AL 的滚动条预留、可视区尺寸和所在侧。先验证双侧预留和镜像空槽，继续由 AUI 管理轨道、滑块、拖动和外观。
- **像素取整**　AL 保留小数坐标，AUI 通过 [DevicePixelGrid](../common/src/main/java/com/sighs/apricityui/render/DevicePixelGrid.java#L17) 对齐纹理。可用宽 100 的三等分网格，按 1.25 倍和 1.5 倍显示，检查相邻边是否重合、总宽是否守恒。若出现缝隙，比较统一取整左右边再相减与分别取整起点和宽度的差异，保留 [Grid 小数尺寸测试](../common/src/test/java/com/sighs/apricityui/webapi/LayoutPositionTest.java#L1792)。

### 可选扩展，锚点浮层放置

| 调用方 | 现有策略 |
| --- | --- |
| [Tooltip](../common/src/main/java/com/sighs/apricityui/ui/Tooltip.java#L235) | 贴近指针，空间不足时换边，再限制到视口内。 |
| [ContextMenu](../common/src/main/java/com/sighs/apricityui/ui/ContextMenu.java#L248) | 把菜单位置限制在视口内。 |
| [SelectPopup](../common/src/main/java/com/sighs/apricityui/element/SelectPopup.java#L323) | 优先向下，按照期望高度、96 的阈值和上下空间选择方向。 |
| [ThemeSwitcher](../common/src/main/java/com/sighs/apricityui/element/ThemeSwitcher.java#L399) | 优先向上，按剩余空间限制面板最大高度。 |

- **可共享的几何**　给定同一坐标系内的锚点矩形、视口、浮层实测尺寸、间距和候选方向，求可用空间、最终方向和位置。若限宽后文字换行，需按新宽度重新测量再定位。先用屏幕四角、窄视口和多行锚点验证能否复用。
- **控件保留的决定**　方向偏好、最少行数、样式写入、重新测量时机、焦点和开关状态。独立修正 [Tooltip 的估宽](../common/src/main/java/com/sighs/apricityui/ui/Tooltip.java#L47) 时，用最终译文和真实字体替代翻译键及[固定字宽估算](../common/src/main/java/com/sighs/apricityui/ui/Tooltip.java#L110)，并回归不同语言与字号。

## 已迁移的布局能力与保留边界

### 盒模型、约束和宿主输入

- **布局算法**　AL 负责块布局、行内排版、浮动、Flex、Grid、表格、绝对定位、固定定位和粘性定位。[Size](../common/src/main/java/com/sighs/apricityui/layout/Size.java#L162)、[Position](../common/src/main/java/com/sighs/apricityui/layout/Position.java#L23)、[Box](../common/src/main/java/com/sighs/apricityui/layout/Box.java#L587) 和 [Layout](../common/src/main/java/com/sighs/apricityui/layout/Layout.java#L77) 从布局树取得尺寸、位置、盒边和内容范围。选择器、级联、继承、CSS 字符串与 `CssLength` 的解析留在 AUI。
- **尺寸查询**　[根约束](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/host/LayoutConstraints.java#L21) 分为固定、最多和不限定。它们描述外部限制。内容自己需要多大则由 [LayoutTree](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/LayoutTree.java#L195) 的 `minContent`、`natural`、`naturalAtContentWidth` 等查询回答。最终尺寸用 `resolveSize` 或布局结果。遇到新的测量需求，先区分这三类问题。
- **资源和控件**　[AuiLayoutBridge](../common/src/main/java/com/sighs/apricityui/layout/AuiLayoutBridge.java#L99) 提供图片、画布、iframe 和 select 的固有尺寸，以及[宿主字体度量](../common/src/main/java/com/sighs/apricityui/layout/AuiLayoutBridge.java#L243)。[AL](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/measure/IntrinsicMeasurement.java#L38) 按测量输入和依赖版本复用结果。select 的箭头余量、行高和选中文字仍由控件测量。[ImageGeometry](../common/src/main/java/com/sighs/apricityui/render/ImageGeometry.java#L8) 处理盒内图片怎么画，不改变周围元素的布局。
- **Grid**　[GridSyntax](../common/src/main/java/com/sighs/apricityui/layout/GridSyntax.java#L14) 生成结构化 `GridTemplate`。[hasGridContainingBlock](../common/src/main/java/com/sighs/apricityui/layout/AuiLayoutBridge.java#L314) 扫描祖先以决定是否传入绝对定位项的放置声明。轨道展开与[绝对项区域](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/grid/GridLayout.java#L1232) 由 AL 计算。调整输入传递时应保留现有绝对定位回归。
- **滚动**　[ScrollbarStyle](../common/src/main/java/com/sighs/apricityui/style/ScrollbarStyle.java#L15) 处理 body 向视口传递溢出设置、本地滚动容器、伪元素和设备像素换算。AL 计算 [ScrollMetrics](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/scroll/ScrollMetrics.java#L8) 中的内容范围、可视尺寸、滚动上限和滚动条预留空间。[ScrollPass](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/scroll/ScrollPass.java#L5) 支持分步完成计算，[AUI](../common/src/main/java/com/sighs/apricityui/layout/LayoutCommit.java#L201) 安排何时推进与发布。

### 已完成，统一文字行几何结果

- [LayoutTree](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/LayoutTree.java) 的 `getInlineLayout(node)` 为普通流、浮动混排、Flex/Grid 直接文字和叶子文字返回完整视觉行。`input` 和 `textarea` 通过 `getControlTextLayout(owner, text, available)` 传入显示值和内容区尺寸，得到相同的 [InlineLayoutResult](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/InlineLayoutResult.java)。只查询换行时继续用 `getWrappedText(node)`。
- [LineBox](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/LineBox.java) 记录行和片段相对内容区左上角的矩形与基线。AL 先完成浮动避让、对齐和混合字号的基线调整。图片等行内对象也在所在行中。滚动和视觉变换由 AUI 在使用时应用。
- 文字片段的 `[start, end)` 按该片段文字输入的 UTF-16 偏移计数，包含换行器消费的分隔符。绘制内容可以短于这个区间。[SelectionUnits](../common/src/main/java/com/sighs/apricityui/behavior/SelectionUnits.java) 将这些偏移换算回 DOM 原文，处理空白折叠和大小写变换。
- [TextFlowGeometry](../common/src/main/java/com/sighs/apricityui/layout/TextFlowGeometry.java) 和 [AbstractText](../common/src/main/java/com/sighs/apricityui/element/AbstractText.java) 在 AL 结果上补充宿主字体的字符停靠点，供绘制、点击、拖选和光标移动共用。CSS 解析、密码遮罩、输入编辑和省略号绘制留在 AUI。
- 旧的普通流和 Flex/Grid 直接文字查询接口已移除。

### 布局失效与绘制缓存

- AL 通过 [markDirty 和 markSubtreeDirty](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/LayoutTree.java#L102) 或 [LayoutSource](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/host/LayoutSource.java#L74) 的宿主版本判断哪些布局输入已改变。[LayoutReport](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/geometry/LayoutReport.java#L4) 描述一次 `compute` 的计算、复用与测量数量。它没有列出 AUI 这一帧需要重绘的节点。
- AUI 的 [LayoutInvalidation](../common/src/main/java/com/sighs/apricityui/layout/LayoutInvalidation.java#L117) 和 [LayoutState](../common/src/main/java/com/sighs/apricityui/layout/LayoutState.java#L311) 还要跟踪 DOM 和样式变化、滚动、已提交矩形、世界变换与绘制快照。建议两边分别记录各自的变化。可用 `LayoutPositionDependencyTest`、`OutOfFlowInvalidationTest`、`ScrollCommitTest` 检查哪些操作需要重排、哪些只更新画面。
- 可以进一步减少 AL 需要了解的控件细节。例如 [LayoutSource](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/host/LayoutSource.java#L47) 暴露译文与控件基线标记，[NormalFlow](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/block/NormalFlow.java#L482) 会读取译文。后续可评估传最终显示文字与基线策略，翻译和控件分类继续由 AUI 负责。

## 如何验证后续修改

1. **同一输入，两种接入**　[LayoutSizingParityTest](../common/src/test/java/com/sighs/apricityui/layout/LayoutSizingParityTest.java#L45) 对照外框、内容区、基线、文字行和滚动范围。后续新增尺寸规则时，给两种接入方式传入相同的结构化样式，同时用具体数值验证结果。
2. **修改后再还原**　沿用 [AL 的浏览器几何回放方法](../targets/apricitylayout/wpt/README.md#L69)。每次调整和恢复宽度、文本或滚动后，拿已有树与重新建树的结果逐项比较。主动滚动和复杂混排仍有[覆盖缺口](../targets/apricitylayout/wpt/README.md#L54)，应补针对性样例。几何一致后再测 AUI 的点击、选区与绘制。
3. **浏览器回放基准**　在 AL 目录执行 `./gradlew build wptVerify wptSelfTest --offline`。原始基准下 783 个可回放页面的增量布局和重新建树结果全部一致，777 页通过，0 页判定失败，6 页仍有转换或断言限制。保留[原有基准](../targets/apricitylayout/wpt/baseline.json)、样例和 0.25 像素容差。

### Flex 参考页的横坐标偏差已修复

`flexbox-justify-content-horiz-006-ref.xhtml` 用从右到左的行内块模拟 Flex 对齐。[回放程序](../targets/apricitylayout/wpt/java/com/sighs/apricitylayout/wpt/Replay.java) 原先仍定义旧的 `alignedX()`，新接口读不到它。现在按[采集时的约定](../targets/apricitylayout/wpt/tools/probe.js#L153)传入行首、居中或行尾对齐，并传入节点的排版方向。Flex 分配算法保持原样。

宽 200 的容器里，两个行内块分别宽 10 和 50，居中后两侧各留 70。加上页面左边距 8，节点 34 的横坐标从 8 恢复为 **78**，与 Chromium 完全相同。[AUI 对照测试](../common/src/test/java/com/sighs/apricityui/webapi/NormalFlowInlineTest.java#L26) 验证了 Flex 与行内块两种排法。在两种排法中，第一个元素相对容器的横坐标均为 120，第二个均为 70。

两张 Flex 参考页与一张书写方向参考页此前超出容差的 22 个坐标均已精确匹配。额外用零容差检查时，其他分数宽度和位置仍有最多约 0.016 像素的取整差异。

## 参考代码与测试

| 主题 | AUI | AL |
| --- | --- | --- |
| 布局绑定和自然尺寸 | [AuiLayoutBridge](../common/src/main/java/com/sighs/apricityui/layout/AuiLayoutBridge.java#L45)、[Size](../common/src/main/java/com/sighs/apricityui/layout/Size.java#L162)、[AuiLayoutBridgeTest](../targets/neoforge-1.21.1/src/test/java/com/sighs/apricityui/layout/AuiLayoutBridgeTest.java#L16) | [LayoutTree](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/LayoutTree.java#L44)、[RetainedLayoutTest](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/RetainedLayoutTest.java#L54) |
| 普通文字、浮动和行基线 | [NormalFlowInlineTest](../common/src/test/java/com/sighs/apricityui/webapi/NormalFlowInlineTest.java#L26)、[TextRunBaselineAlignmentTest](../common/src/test/java/com/sighs/apricityui/webapi/TextRunBaselineAlignmentTest.java#L21)、[FloatStickyBrowserGeometryTest](../targets/neoforge-1.21.1/src/test/java/com/sighs/apricityui/layout/FloatStickyBrowserGeometryTest.java#L193) | [NormalFlow](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/block/NormalFlow.java#L152)、[LineBoxLayout](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/inline/LineBoxLayout.java#L125) |
| 行内选择、对象和编辑 | [TextSelectionPrecisionTest](../common/src/test/java/com/sighs/apricityui/webapi/TextSelectionPrecisionTest.java#L150)、[ControlTextLayoutTest](../common/src/test/java/com/sighs/apricityui/element/ControlTextLayoutTest.java#L17)、[RichTextObjectTest](../common/src/test/java/com/sighs/apricityui/webapi/RichTextObjectTest.java#L256) | [InlineLayoutResult](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/InlineLayoutResult.java#L16)、[InlineContent](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/InlineContent.java#L182) |
| 滚动及定位 | [ScrollCommitTest](../common/src/test/java/com/sighs/apricityui/layout/ScrollCommitTest.java#L106)、[RootScrollTest](../common/src/test/java/com/sighs/apricityui/webapi/RootScrollTest.java) | [ScrollPositionTest](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/ScrollPositionTest.java#L42)、[ScrollMetrics](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/scroll/ScrollMetrics.java#L8) |
| 提示框和下拉面板 | [TooltipTest](../common/src/test/java/com/sighs/apricityui/webapi/TooltipTest.java#L21)、[ContextMenuTest](../common/src/test/java/com/sighs/apricityui/webapi/ContextMenuTest.java)、[SelectCompatibilityTest](../targets/neoforge-26.3/src/test/java/com/sighs/apricityui/webapi/SelectCompatibilityTest.java) | 可选的通用放置接口，当前尚未实现。 |
| 检查器和滚动条 | [DevToolsController](../common/src/main/java/com/sighs/apricityui/dev/devtools/DevToolsController.java#L1454)、[ScrollGeometryTest](../common/src/test/java/com/sighs/apricityui/render/ScrollGeometryTest.java#L21) | [LayoutResult](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/geometry/LayoutResult.java#L18)、[ScrollMetrics](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/scroll/ScrollMetrics.java#L8) |
| 缓存与定位输入 | [LayoutState](../common/src/main/java/com/sighs/apricityui/layout/LayoutState.java#L311)、[GridLayoutTest](../common/src/test/java/com/sighs/apricityui/layout/GridLayoutTest.java#L165)、[AbsoluteContainingBlockTest](../common/src/test/java/com/sighs/apricityui/webapi/AbsoluteContainingBlockTest.java) | [TreeState](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/tree/TreeState.java#L275)、[GridLayout.absoluteArea](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/grid/GridLayout.java#L1232) |
