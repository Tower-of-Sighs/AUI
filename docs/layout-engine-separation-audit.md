# AUI 到 AL 的布局引擎分离审计

**锚点浮层放置已抽取，五项工作均已完成。** 提示框、右键菜单、下拉框、换肤面板和取色器共用 AL 的位置计算。AUI 决定浮层跟随谁、优先放在哪一侧，以及何时测量和刷新。AL 根据给定的矩形和尺寸计算剩余空间、换边和边缘避让。

2026-12-23 的调研最初对照了 AUI `77ac9fd2` 和 ApricityLayout（AL）`4e0aadc`。2026-12-24 的行内布局与回放修复基于 AUI `7cf4316a` 和 AL `904716c`，滚动核对基于 AUI `a67f6a34` 和 AL `5f43e6b`。限行与盒区域核对基于 AUI `f652a694` 和 AL `dbd2380`，锚点浮层核对基于 AUI `f41ceb5c` 和 AL `ab30646`。默认的[依赖版本](../gradle.properties#L9)仍为 `0.5.0`，验证本文改动需通过[本地组合构建](../common/settings.gradle#L19)启用 `-PuseLocalApricityLayout=true`。

## 建议实施顺序

| 顺序 | 工作 | 依据与完成标准 |
| --- | --- | --- |
| 已完成 | 统一独立树与绑定树的尺寸规则 | 盒模型决定最小和最大尺寸的范围。两种接入方式共用 Flex 收缩算法，已有 17 项自动对照测试。 |
| 已完成 | 分开行内换行和独立绘制 | AL 给出每行覆盖的范围。AUI 逐行绘制和命中，切换外观时断行、基线、后缀和选区保持稳定。 |
| 已完成 | 核对滚动快速平移 | 两种接入方式都使用 AL 原点。新增样例中，滚动后的位置、盒区域、基线和命中与完整计算一致，纯滚动没有新增测量。 |
| 已完成 | 评估限行范围，复用已有盒区域 | 混合行高和并排文字项按实际排版限行，视口裁剪单独处理。调试器与纹理绘制复用 AL 盒，滚动条空槽与相邻像素边界已验证。 |
| 已完成 | 评估并抽取锚点浮层放置 | 五个控件共用视口边界和放置计算，四角、窄视口、跨行锚点、译文和字号变化都有数值验证。 |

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

- **最小和最大尺寸**　宽 50、最大宽 15、左右内边距各 2、无边框时，`content-box` 允许外框宽到 19，`border-box` 则把外框限制到 15。[Sizing](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/Sizing.java#L415)、[浮动避让](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/block/NormalFlow.java#L814)、[表格行高](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/table/TableLayout.java#L228) 和 [Flex 分配](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/flex/FlexLayout.java#L1010) 统一按盒模型处理边框与内边距。滚动条预留空间在算可用内容尺寸时另扣一次。
- **纵向 Flex**　一个可收缩的块项目含 10 × 10 的子块，`flex-basis` 为 120 时可以缩进高度为 80 的容器。[自动最小尺寸](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/flex/FlexLayout.java#L1033) 由内容及样式决定。若子块高 100，自动下限会保护内容，明确指定 `min-height: 0` 可让项目缩到 80。多余空间如何分给相邻项目见 [FlexMinMaxDistributionTest](../common/src/test/java/com/sighs/apricityui/webapi/FlexMinMaxDistributionTest.java)。
- **子元素百分比**　[提前测量父级](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/Sizing.java#L795) 和最终布局按相同规则扣除内边距。父级内容高度限制为 20、上下内边距各 2 时，高度为 100% 的子元素也得到 20。由宽高比推导高度的情况同样有[回归测试](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/RetainedLayoutTest.java#L702)。
- **接入注意事项**　需要限制外框的控件应明确传入 `border-box`，如[右键菜单](../common/src/main/java/com/sighs/apricityui/ui/ContextMenu.java#L33)。允许内容缩小的面板可明确设置最小高度，如[弹窗内容区](../common/src/main/java/com/sighs/apricityui/ui/DialogWindow.java#L107)。继续由 AUI 解析这些样式，AL 无需根据宿主类型猜测尺寸含义。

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
- **按实际行点击**　[Rect](../common/src/main/java/com/sighs/apricityui/render/Rect.java) 和 [HitTestCache](../common/src/main/java/com/sighs/apricityui/render/HitTestCache.java) 使用同一组逐行矩形。多行的外接框仍用于整体定位，短行末尾的空白不会命中该元素。滚动后的元素位置由 AL 计算，AUI 应用行内片段的位移、裁剪和视觉变换。
- **回归测试**　[InlineLayoutTest](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/layout/inline/InlineLayoutTest.java) 覆盖浮动、嵌套、从右到左的首尾边缘及折叠空格。[NormalFlowInlineTest](../common/src/test/java/com/sighs/apricityui/webapi/NormalFlowInlineTest.java) 对照断行、基线和后缀。[绘制测试](../common/src/test/java/com/sighs/apricityui/webapi/TextSelectionRenderEdgeTest.java) 记录实际的文字调用与绘制顶点，[命中测试](../common/src/test/java/com/sighs/apricityui/event/InlineFragmentHitTest.java) 检查跨行拖选、变换及滚动后点击，[富文本测试](../common/src/test/java/com/sighs/apricityui/webapi/RichTextObjectTest.java) 检查图片占位、重叠点击与光标顺序。

**行内布局修改时的验证结果**　AL 的 272 项、AUI 公共模块的 1558 项和 NeoForge 1.21.1 的 1587 项测试全部通过。3 个 NeoForge、3 个 Fabric 和 4 个 Forge 目标均构建成功。每个目标都运行了同一组 120 项重点测试，普通版与精简版包内均包含本地 AL 新接口。绘制和鼠标操作通过自动化测试验证，未启动游戏实测。

### 3. 已完成，核对滚动快速平移与完整布局

**前后对照**　只改变滚动位置时，元素可以沿用原来的大小和断行。下表记录同一滚动位置下的差异，单位为布局像素。前两项由 AUI 的提交顺序和变换缓存引起，第三项出在 AL 完整重排时的定位计算。

| 样例 | 修复前的快速路径 | 修复前的完整计算 | 修复后两条路径 |
| --- | ---: | ---: | ---: |
| 内外层同时滚动，内层缩放 1.25 倍，中间父元素带负外边距。比较外边距前的横坐标 | −13.30 | −6.65 | **−6.65** |
| 父元素放大 2 倍，子元素缩小到 0.5 倍。向下滚动 10 后，比较变换矩阵的纵向平移量 | 0 | −10 | **−10** |
| 视口滚动 (4.5, 10.25)，固定元素未指定四边位置。比较其外框左上角 | (8, 20) | (3.5, 9.75) | **(8, 20)** |

**浏览器复核**　使用本机 Edge 155.0.4283.62，设备像素比为 4，直接载入下方 `ScrollCommitTest` 中的页面。视口滚动后，固定元素在重新布局前后均为 (8, 20)，绝对定位元素从 (28, 30) 移到 (23.5, 19.75)。父子缩放样例中，子元素的布局位置上移 10，变换再向上移动 10，浏览器测得的屏幕纵坐标为 −20。嵌套滚动按浏览器实际滚动量核对，外层横向滚动 6.75 后，中间父框左边缘从 −3 移到 −9.75。

- **AL 计算位置**　独立树的 [updateOrigins](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/tree/TreeState.java#L312) 和绑定树的 [renderOrigin](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/LayoutTree.java#L202) 使用同一个 [Positioning.forRender](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/positioned/Positioning.java#L78)。[withRenderOrigin](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/geometry/LayoutResult.java#L49) 从外边距前的原点更新各层盒与基线，复用尺寸。固定元素在某一轴两端都为 `auto` 时，[静态位置](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/positioned/AbsoluteLayout.java#L106) 使用父级未滚动、未吸附时的位置，保留布局偏移和外边距。
- **AUI 更新画面和点击区域**　[Document](../common/src/main/java/com/sighs/apricityui/init/Document.java#L1014) 记录本帧滚动的容器。[LayoutCommit](../common/src/main/java/com/sighs/apricityui/layout/LayoutCommit.java#L433) 先更新受影响的全部矩形，再计算依赖祖先位置的变换。这样计算内层缩放时就不会提前重建父框并再次平移它。两次缩放可能只在某一帧互相抵消，因此复用变换前还要确认整条祖先路径都没有变换。[Rect.moveTo](../common/src/main/java/com/sighs/apricityui/render/Rect.java#L279) 同步移动行内片段。尺寸等其他布局输入变化时仍重新构建矩形。
- **接口调整**　移除了 AUI 的 `ScrollShift`、`accumulateShift` 和 AL 的 `LayoutTree.hasStickyAncestorOrSelf`。普通元素、粘性元素及其后代都按 AL 当前原点更新。拖动滚动条时 AUI 在派发事件前调用 `commitImmediateScroll(element)`。

**如何复核**

1. [ScrollCommitTest](../common/src/test/java/com/sighs/apricityui/layout/ScrollCommitTest.java#L136) 先读取有效的已提交矩形，把 `position` 与 `Position.forRender` 对照，再将边框盒与 `AuiLayoutBridge.resolve` 的结果对照。随后保留当前滚动量、清空子树布局缓存并强制完整提交，逐一比较边框盒、内边距盒、可视区、内容盒和基线。只调用普通提交可能复用原先的矩形，无法发现固定元素的跳动。
2. [ScrollPositionTest](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/ScrollPositionTest.java#L84) 在独立树上对照纯滚动与 `markSubtreeDirty` 后的完整计算。覆盖双轴小数位移、负外边距、绝对定位跳过静态滚动容器、吸附与释放、固定子树及回到原位。逐帧比较局部文字行与基线，纯滚动时测量探针和字宽回调新增次数均为 **0**。
3. [ScrollHitParityTest](../common/src/test/java/com/sighs/apricityui/event/ScrollHitParityTest.java#L29) 先点击建立命中缓存，同时滚动两层，再回到原位。每次都在相同坐标对照强制重新提交后的命中结果，检查短行空白、裁剪、光标偏移和文字行复用。另用[吸顶样例](../common/src/test/java/com/sighs/apricityui/layout/ScrollCommitTest.java#L212)验证标题内文字从吸顶到释放再回到起点时，纵坐标依次为 10、−15 和 25，与 Edge 一致。AUI 在这三次滚动中的新增测量次数均为 **0**。

**补充抽查**　另在本地用 AL 独立树连续滚动。吸顶容器分别使用块、Flex、Grid 布局，内层滚动容器分别使用静态和相对定位，共 6 种组合。用随机种子 724 为每种组合生成 64 帧双轴小数位移，最后回到原点。每一帧都与相同滚动位置下的新树比较，390 帧共核对 133,380 个数值，最大差值为 0，纯滚动没有新增测量。这项抽查未计入仓库单元测试总数。

**滚动修改时的验证结果**　AL 的 274 项、AUI 公共模块的 1,563 项和 NeoForge 1.21.1 的 1,592 项测试全部通过。AL 的 `wptVerify` 和 `wptSelfTest` 通过，783 个可回放页面的增量布局均与新树一致，原有基准和容差保持不变。主动滚动由上面的专门测试和 Edge 实测覆盖。

使用本地 AL 的 3 个 NeoForge、3 个 Fabric 和 4 个 Forge 目标均构建成功，无失败或跳过的测试。逐个检查了普通版和精简版共 20 个包，每个包内的 171 个 AL 类都与本地构建一致。未启动 Minecraft 实测，也未测量游戏帧率。

### 4. 已完成，评估限行范围，复用已有盒区域

#### 完整文字、限行和视口裁剪

| 样例 | 观察到的问题 | 修正后 |
| --- | --- | --- |
| 并排的 Flex 或 Grid 文字项分别是 `A\nB` 和 `C\nD`，各限一行 | AUI 按整份行列表计数，只画出 A | **A 和 C 同时显示**，点击各自行首得到原文偏移 0 和 3，复制得到 `A\nBC\nD` |
| 混排行高为 20 和 10，限一行 | 在 AL `dbd2380` 上实测，限一行仍占 **30** | 自动高度 **20**，完整滚动高度 **30**。将行数改为 2、取消限制、再改回 1，高度依次为 30、30、20 |
| 三行文字各高 20，视口高 20，未设行数上限 | 自身或父级裁掉的文字仍能被鼠标点中 | 向下滚动 20，原位置命中第二行，偏移为 2。滚出去的第一行不再命中，仍复用同一份文字行 |
| 限一行，行尾带图片且开启省略号 | 末尾没有文字片段可附加标记，隐藏的图片还可能被点击 | 放得下时保留图片并单独画一次 `...`。放不下时依次退回前面的图片或文字，缩短背景和点击区域，隐藏被省略图片的选框 |

- **AL 标记限行边界**　[LineBox.clamp()](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/LineBox.java#L15) 区分普通行 `NONE`、最后显示的一行 `LAST_VISIBLE` 和被限行隐藏的行 `HIDDEN`。只有后面还有行被隐藏时才标出末行。[普通流](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/block/NormalFlow.java#L303) 使用基线对齐后的实际行底计算自动高度，保留独立块与需要计入高度的浮动。[直接文字和叶子文字](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/inline/LineBoxLayout.java#L125) 每个文字项单独计数。行的 `availableLeft()` 和 `availableRight()` 给出避开浮动、分配项目或网格列后的可用左右边界。完整来源区间、行内对象及[滚动范围](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/ScrollArea.java#L93)仍可查询。
- **AUI 处理显示和操作**　[TextFlowGeometry](../common/src/main/java/com/sighs/apricityui/layout/TextFlowGeometry.java#L163) 根据字体宽度预留省略号，原文恰好也是 `...` 时，省略标记仍然没有可选字符。[鼠标命中](../common/src/main/java/com/sighs/apricityui/behavior/TextSelection.java#L97) 还会检查自身及祖先的溢出裁剪，拖选出界时仍能找到附近的可见位置。[键盘导航](../common/src/main/java/com/sighs/apricityui/behavior/richtext/RichTextNavigation.java#L16) 保留完整行和图片占位。限行隐藏的对象、后代、光标和选框不显示，解除限制后恢复。滚动只能改变视口看到的位置，不能解除限行。
- **交叉验证**　[独立树测试](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/layout/inline/InlineLayoutTest.java#L560) 覆盖混排行高、叶子、浮动边界和直接文字。[两种接入方式对照](../common/src/test/java/com/sighs/apricityui/layout/LayoutSizingParityTest.java#L93) 中，块、Flex、Grid 三行各高 18，限两行后的布局高度均为 36，滚动高度均为 54。[LineClampTest](../common/src/test/java/com/sighs/apricityui/webapi/LineClampTest.java) 覆盖修改和还原文字、宽度、滚动及 Flex 换行开关。[绘制测试](../common/src/test/java/com/sighs/apricityui/webapi/TextSelectionRenderEdgeTest.java#L318) 覆盖两种书写方向下的图片、背景和选框。保留了 [Flex 复制](../common/src/test/java/com/sighs/apricityui/webapi/FlexDirectTextWrapTest.java#L50)、[富文本键盘选择](../common/src/test/java/com/sighs/apricityui/webapi/RichTextSelectionTest.java#L83)、[文字换行](../common/src/test/java/com/sighs/apricityui/layout/BrowserTextWrappingTest.java)和[绝对定位限宽](../common/src/test/java/com/sighs/apricityui/layout/AbsoluteTextShrinkToFitTest.java)回归。

**修改后再还原**　额外在本地用 AL 独立树对照了 1,296 次。普通文字、Flex、Grid、文字与图片混排、左浮动混排、右浮动混排各测两种书写方向。宽度依次为 48、31、48，文字先缩短再恢复，行数上限按 1、2、取消、1 切换，每次都把纵向滚动输入从 0 改为 3.5 再归零。复用原树和每次新建树的四层盒、基线、滚动高度与上限、行边界、限行标记及片段位置和原文范围完全一致。这项抽查未计入仓库单元测试总数。

#### 调试器与滚动条

[Element.getLayoutResult()](../common/src/main/java/com/sighs/apricityui/init/Element.java#L2444) 优先读取当前已提交的 [LayoutResult](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/geometry/LayoutResult.java#L21)。[盒模型面板](../common/src/main/java/com/sighs/apricityui/dev/devtools/DevToolsInspector.java#L429) 显示缩放前的尺寸。[高亮](../common/src/main/java/com/sighs/apricityui/dev/devtools/DevToolsController.java#L1456) 和 [DOM.getBoxModel](../common/src/main/java/com/sighs/apricityui/dev/debug/DebugDom.java#L86) 共用[四角投影](../common/src/main/java/com/sighs/apricityui/dev/DebugBoxModel.java)，前者按实际四边形着色，后者返回屏幕外接矩形并增加 `client` 区域。

- [面板样例](../common/src/test/java/com/sighs/apricityui/dev/devtools/DevToolsBoxModelTest.java#L47) 的外框为 124 × 72，去掉边框后 `paddingBox` 宽 120。左右各预留 8 后，`clientBox` 宽 104，再扣左右各 10 的内边距，`contentBox` 为 **84 × 60**。原先直接从外框扣边框和内边距会算出 100 的内容宽。父级放大两倍时面板仍显示 84 × 60。测试还核对了不同视口比例、负外边距、旋转 45° 再恢复，以及[旋转 90° 后的调试协议数据](../common/src/test/java/com/sighs/apricityui/dev/debug/DebugDomTest.java#L20)。
- [双侧滚动槽样例](../common/src/test/java/com/sighs/apricityui/render/ScrollGeometryTest.java#L101) 中，宽 100、高 60，左右和底部各留 8，可视区为 **84 × 52**。从左到右、从右到左、再恢复原方向，真实滑块都能按下和松开，另一侧空槽及其底角都不会触发拖动。交互过程中新增测量 **0** 次。[ScrollModel](../common/src/main/java/com/sighs/apricityui/behavior/ScrollModel.java#L298) 已能复用 AL 的预留尺寸、侧别和可视区，轨道、滑块和事件继续由 AUI 管理。

#### 相邻纹理的像素取整

[三等分网格测试](../common/src/test/java/com/sighs/apricityui/element/TextureGeometryTest.java) 让两个画布夹着一个内嵌网页。AL 仍为每列保留 [100 / 3 的小数宽度](../common/src/test/java/com/sighs/apricityui/webapi/LayoutPositionTest.java#L1792)。AUI 的 [DevicePixelGrid](../common/src/main/java/com/sighs/apricityui/render/DevicePixelGrid.java#L16) 分别对内容盒的四条边取整，再相减得到绘制宽高。

| 显示比例 | 原先各列宽度分别取整，单位为设备像素 | 共用相邻边界后的三列宽度 | 总宽 |
| --- | --- | --- | ---: |
| 1 倍 | 33 + 33 + 33，少 1 | 33 + 34 + 33 | 100 |
| 1.25 倍 | 42 + 42 + 42，重叠 1 | 42 + 41 + 42 | 125 |
| 1.5 倍 | 50 + 50 + 50 | 50 + 50 + 50 | 150 |

[Canvas](../common/src/main/java/com/sighs/apricityui/element/Canvas.java#L372) 和 [Iframe](../common/src/main/java/com/sighs/apricityui/element/Iframe.java#L817) 只对绘制目标取整，纯滚动时底图尺寸保持稳定。内嵌网页把指针映射到同一绘制范围，拖动途中布局暂时失效也能送达松开事件。目标尺寸和底图可能相差一个设备像素，实际采样清晰度仍需在游戏中观察。

**接口与复核方式**　直接构造 `LineBox` 的调用方要为每行传入可用左右边界和限行标记，查询方可按 [AL 使用说明](../targets/apricitylayout/README.md#L148) 读取结果。用 `jdeps` 检查本地 AL 包，模块依赖仅有 `java.base`。AUI 沿用仓库的本地组合构建开关，公共模块运行 `./gradlew -p common test -PuseLocalApricityLayout=true --offline`，各目标在自己的目录运行 `./gradlew build -PuseLocalApricityLayout=true --offline`。多个 Gradle 版本会写入同一份 AL 输出目录，逐个构建即可避免相互覆盖。

**限行与盒区域修改时的验证结果**　AL 的 277 项、AUI 公共模块的 1,588 项和 NeoForge 1.21.1 的 1,617 项测试全部通过。`wptVerify` 和 `wptSelfTest` 通过，783 个可回放页面的增量计算与重新建树一致，777 页通过，新增回归为 0，原有基准和 0.25 像素容差未改。

3 个 NeoForge、3 个 Fabric 和 4 个 Forge 目标全部构建成功，均运行了同一组 203 项重点测试，无失败或跳过。并行验证时，部分任务曾相互覆盖 AL 编译文件，改用独立输出目录重跑后通过。普通版和精简版共 20 个包内的 172 个 AL 类均与本地构建逐字节一致，类文件版本为 Java 8。本轮通过自动化测试验证绘制和交互，未启动 Minecraft 或实测 GPU 采样效果。

### 5. 已完成，评估并抽取锚点浮层放置

**评估结论**　五处都需要把浮层移回可用视口。下拉框和换肤面板还共用同一个判断规则。首选侧能放下期望高度或达到控件给定的阈值时保留方向，否则选择空间较大的一侧，空间相同时保留首选侧。提示框和取色器则共用沿单轴尝试另一边的计算。这些计算已集中到 [AnchorPlacement](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/geometry/AnchorPlacement.java)。它可在 Java 8 中单独使用，[示例](../targets/apricitylayout/README.md#L158)无需创建布局树。

| 调用方 | AUI 给出的规则 | AL 计算的结果 |
| --- | --- | --- |
| [Tooltip](../common/src/main/java/com/sighs/apricityui/ui/Tooltip.java#L209) | 指针默认偏移 (14, 18)，视口留 6。先按最终译文、字体和限宽排版。 | `beside` 分别判断左右和上下是否需要换边，再平移到可用区域。 |
| [ContextMenu](../common/src/main/java/com/sighs/apricityui/ui/ContextMenu.java#L245) | 视口留 4。先应用样式，再取动画缩放前的边框盒。过长时菜单内部可滚动。 | `at` 从点击位置向内平移，不绕指针换边。 |
| [SelectPopup](../common/src/main/java/com/sighs/apricityui/element/SelectPopup.java#L324) | 优先向下，视口留 4。期望高度按最多 12 行、每行 28 和边框内边距 6 计算，阈值 96，最少预留 30。 | `vertical` 返回方向和可分配的面板范围。视口很小时，最小宽高也受可用区域限制。 |
| [ThemeSwitcher](../common/src/main/java/com/sighs/apricityui/element/ThemeSwitcher.java#L419) | 优先向上，面板宽 300，视口留 8，按钮间距 10，阈值 160。高度受所选侧的可用空间限制。 | 同样用 `vertical`。向上展开时以结果的下边缘定位，内容较少时仍贴近按钮。 |
| [ColorPicker](../common/src/main/java/com/sighs/apricityui/ui/ColorPicker.java#L278) | 从[检查器色块](../common/src/main/java/com/sighs/apricityui/dev/devtools/DevToolsInspector.java#L286)打开时侧距 10、向上偏移 40，视口留 8。输入框生成后测量，切换格式再测。 | `horizontal` 先右后左。无锚点时从实测居中位置调用 `at`，移除原先固定的 288 × 476 估值。 |

**坐标和测量边界**　[AuiLayoutBridge.placement](../common/src/main/java/com/sighs/apricityui/layout/AuiLayoutBridge.java#L59) 读取所属文档的布局视口。AUI 将屏幕指针换算为文档坐标，元素锚点取视觉变换后的矩形。AL 的 `bounds()` 扣除视口留白。对会换行的内容，AUI 先应用宽度限制，再读取布局给出的边框盒高度。`at`、`beside` 和 `horizontal` 保留实测大小，超出可用尺寸时贴近左边或上边。`vertical` 给出所选侧剩余高度和面板上限，两侧都很窄时为保留可操作高度可能覆盖一部分锚点。

**宿主保留的行为**　提示框在挂载和下一帧测量，在移动更新中发现视口或字体度量版本变化时重测。普通指针移动复用测量结果，提示文字高于可用视口时裁剪。右键菜单和下拉框在打开和下一帧定位。换肤面板在打开时定位，保持打开期间只在文档视口版本变化时重新计算。样式解析、翻译、焦点、滚动交互、开关和动画仍由 AUI 处理。

#### 数值复核

| 用例 | 结果，单位为布局像素 |
| --- | --- |
| [四角与换边](../common/src/test/java/com/sighs/apricityui/webapi/TooltipTest.java) | 320 × 200 视口内，100 × 40 的提示框随指针从 (10, 10) 移到 (310, 190)，左上角从 (24, 28) 移到 (196, 132)。四角逐一核对，移动调用期间新增测量为 0。 |
| [译文与限宽](../common/src/test/java/com/sighs/apricityui/webapi/TooltipTest.java) | 为同一个键提供 `Inspect` 和「查看元素」两种译文，字号分别为 11、22，宽度均为实测字宽加 25。普通提示框视口从 480 缩至 116 时，外框宽 104，高为实际行数 × 15 + 20，底边保持在 332。恢复宽度后回到原位。 |
| [方向阈值](../common/src/test/java/com/sighs/apricityui/webapi/AnchoredPanelTest.java) | 四项下拉框下方剩 96 时向下，高 96。少 1 时向上，高 118。两项只需 62，仍向下。换肤面板上方可用高度从 160 减到 159 时由上转下。 |
| [换肤面板缩放](../common/src/test/java/com/sighs/apricityui/webapi/AnchoredPanelTest.java) | 保持面板打开，视口从 320 × 480 缩到 140 × 300 再恢复。面板左上角保持在 (8, 114)，尺寸从 300 × 358 缩到 124 × 178 再恢复。 |
| [窄窗口菜单](../common/src/test/java/com/sighs/apricityui/webapi/ContextMenuTest.java) | 156 × 88 视口内，菜单外框从 (4, 4) 到 (152, 84)。内部滚轮能滚动，外部滚轮能关闭。 |
| [取色器](../common/src/test/java/com/sighs/apricityui/webapi/ColorPickerPlacementTest.java) | 在 640 × 360 的测试页里，靠近右下角的色块让面板翻向左侧，底边为 352。无锚点时，测试样式令 HEX 到 RGB 的高度从 86 变为 150，纵坐标从 137 变为 105，保持居中。 |
| [跨行锚点](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/layout/inline/InlineLayoutTest.java#L455) | 同一个行内元素分成两行，整体外框为 (0, 0, 25, 20)。分别传入首行和末行的 `InlineBox.bounds()`，间距 2，浮层左上角分别为 (15, 12) 和 (0, 22)。选哪一行由宿主决定。 |

**补充抽查**　固定随机种子 724，生成 1 万组视口、锚点和浮层尺寸，分别核对五个控件的放置结果。5 万次计算均符合预期，其中 133 个极矮窗口里的下拉框需要将最小高度压到可用高度。另用[取色器页面](../common/src/main/resources/assets/apricityui/apricity/devtools/color-picker.html)的样式在 640 × 600 的 GUI 视口测量，HEX、RGB、HSL 三种格式均为 288 × 470.1，居中坐标为 (176, 64.95)。这些抽查单独执行，未计入自动测试数量。

**锚点放置验证结果**　AL 的 284 项、AUI 公共模块的 1,602 项和 NeoForge 1.21.1 的 1,631 项测试全部通过。`wptVerify` 和 `wptSelfTest` 通过，783 个可回放页面增量布局与重新建树一致，777 页通过，新增回归为 0。浮层规则由以上专门测试覆盖。

使用本地 AL 构建了 3 个 NeoForge、3 个 Fabric 和 4 个 Forge 目标。全部测试通过，每个目标均运行了 34 项浮层与下拉框重点测试，无跳过。普通版与精简版共 20 个包均包含换肤面板缩放修复，包内的 176 个 AL 类与本地构建逐字节一致。AL 保持 Java 8 字节码，`jdeps` 检查只依赖 `java.base`。本轮在无游戏客户端的环境中验证布局、事件与打包，未启动 Minecraft 实测。

## 已迁移的布局能力与保留边界

### 盒模型、约束和宿主输入

- **布局算法**　AL 负责块布局、行内排版、浮动、Flex、Grid、表格、绝对定位、固定定位和粘性定位。[Size](../common/src/main/java/com/sighs/apricityui/layout/Size.java#L162)、[Position](../common/src/main/java/com/sighs/apricityui/layout/Position.java#L23)、[Box](../common/src/main/java/com/sighs/apricityui/layout/Box.java#L587) 和 [Layout](../common/src/main/java/com/sighs/apricityui/layout/Layout.java#L78) 从布局树取得尺寸、位置、盒边和内容范围。选择器、级联、继承、CSS 字符串与 `CssLength` 的解析留在 AUI。
- **尺寸查询**　[根约束](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/host/LayoutConstraints.java#L21) 分为固定、最多和不限定。它们描述外部限制。内容自己需要多大则由 [LayoutTree](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/LayoutTree.java#L194) 的 `minContent`、`natural`、`naturalAtContentWidth` 等查询回答。最终尺寸用 `resolveSize` 或布局结果。遇到新的测量需求，先区分这三类问题。
- **资源和控件**　[AuiLayoutBridge](../common/src/main/java/com/sighs/apricityui/layout/AuiLayoutBridge.java#L105) 提供图片、画布、iframe 和 select 的固有尺寸，以及[宿主字体度量](../common/src/main/java/com/sighs/apricityui/layout/AuiLayoutBridge.java#L257)。[AL](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/measure/IntrinsicMeasurement.java#L38) 按测量输入和依赖版本复用结果。select 的箭头余量、行高和选中文字仍由控件测量。[ImageGeometry](../common/src/main/java/com/sighs/apricityui/render/ImageGeometry.java#L8) 处理盒内图片怎么画，不改变周围元素的布局。
- **Grid**　[GridSyntax](../common/src/main/java/com/sighs/apricityui/layout/GridSyntax.java#L14) 生成结构化 `GridTemplate`。[hasGridContainingBlock](../common/src/main/java/com/sighs/apricityui/layout/AuiLayoutBridge.java#L328) 扫描祖先以决定是否传入绝对定位项的放置声明。轨道展开与[绝对项区域](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/grid/GridLayout.java#L1235) 由 AL 计算。调整输入传递时应保留现有绝对定位回归。
- **滚动**　[ScrollbarStyle](../common/src/main/java/com/sighs/apricityui/style/ScrollbarStyle.java#L15) 处理 body 向视口传递溢出设置、本地滚动容器、伪元素和设备像素换算。AL 计算 [ScrollMetrics](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/scroll/ScrollMetrics.java#L8) 中的内容范围、可视尺寸、滚动上限和滚动条预留空间。[ScrollPass](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/scroll/ScrollPass.java#L4) 支持分步完成计算，[AUI](../common/src/main/java/com/sighs/apricityui/layout/LayoutCommit.java#L224) 安排何时推进与发布。

### 已完成，统一文字行几何结果

- [LayoutTree](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/LayoutTree.java) 的 `getInlineLayout(node)` 为普通流、浮动混排、Flex/Grid 直接文字和叶子文字返回完整视觉行。`input` 和 `textarea` 通过 `getControlTextLayout(owner, text, available)` 传入显示值和内容区尺寸，得到相同的 [InlineLayoutResult](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/InlineLayoutResult.java)。只查询换行时继续用 `getWrappedText(node)`。
- [LineBox](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/LineBox.java) 记录行和片段相对内容区左上角的矩形与基线。AL 先完成浮动避让、对齐和混合字号的基线调整。图片等行内对象也在所在行中。AUI 将局部文字行放在 AL 给出的内容区原点上，再应用元素自身的文字滚动量和视觉变换。
- 文字片段的 `[start, end)` 按该片段文字输入的 UTF-16 偏移计数，包含换行器消费的分隔符。绘制内容可以短于这个区间。[SelectionUnits](../common/src/main/java/com/sighs/apricityui/behavior/SelectionUnits.java) 将这些偏移换算回 DOM 原文，处理空白折叠和大小写变换。
- [TextFlowGeometry](../common/src/main/java/com/sighs/apricityui/layout/TextFlowGeometry.java) 和 [AbstractText](../common/src/main/java/com/sighs/apricityui/element/AbstractText.java) 在 AL 结果上补充宿主字体的字符停靠点，供绘制、点击、拖选和光标移动共用。CSS 解析、密码遮罩、输入编辑和省略号绘制留在 AUI。
- 旧的普通流和 Flex/Grid 直接文字查询接口已移除。

### 布局失效与绘制缓存

- AL 通过 [markDirty 和 markSubtreeDirty](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/LayoutTree.java#L101) 或 [LayoutSource](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/host/LayoutSource.java#L75) 的宿主版本判断哪些布局输入已改变。[LayoutReport](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/geometry/LayoutReport.java#L4) 描述一次 `compute` 的计算、复用与测量数量。它没有列出 AUI 这一帧需要重绘的节点。
- AUI 的 [LayoutInvalidation](../common/src/main/java/com/sighs/apricityui/layout/LayoutInvalidation.java#L117) 和 [LayoutState](../common/src/main/java/com/sighs/apricityui/layout/LayoutState.java#L311) 还要跟踪 DOM 和样式变化、滚动、已提交矩形、世界变换与绘制快照。建议两边分别记录各自的变化。可用 `LayoutPositionDependencyTest`、`OutOfFlowInvalidationTest`、`ScrollCommitTest` 检查哪些操作需要重排、哪些只更新画面。
- 可以进一步减少 AL 需要了解的控件细节。例如 [LayoutSource](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/host/LayoutSource.java#L50) 暴露译文与控件基线标记，[NormalFlow](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/block/NormalFlow.java#L524) 会读取译文。后续可评估传最终显示文字与基线策略，翻译和控件分类继续由 AUI 负责。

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
| 布局绑定和自然尺寸 | [AuiLayoutBridge](../common/src/main/java/com/sighs/apricityui/layout/AuiLayoutBridge.java#L47)、[Size](../common/src/main/java/com/sighs/apricityui/layout/Size.java#L162)、[AuiLayoutBridgeTest](../targets/neoforge-1.21.1/src/test/java/com/sighs/apricityui/layout/AuiLayoutBridgeTest.java#L16) | [LayoutTree](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/LayoutTree.java#L40)、[RetainedLayoutTest](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/RetainedLayoutTest.java#L54) |
| 普通文字、浮动和行基线 | [NormalFlowInlineTest](../common/src/test/java/com/sighs/apricityui/webapi/NormalFlowInlineTest.java#L26)、[TextRunBaselineAlignmentTest](../common/src/test/java/com/sighs/apricityui/webapi/TextRunBaselineAlignmentTest.java#L21)、[FloatStickyBrowserGeometryTest](../targets/neoforge-1.21.1/src/test/java/com/sighs/apricityui/layout/FloatStickyBrowserGeometryTest.java#L193) | [NormalFlow](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/block/NormalFlow.java#L173)、[LineBoxLayout](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/inline/LineBoxLayout.java#L125) |
| 行内选择、对象和编辑 | [TextSelectionPrecisionTest](../common/src/test/java/com/sighs/apricityui/webapi/TextSelectionPrecisionTest.java#L150)、[ControlTextLayoutTest](../common/src/test/java/com/sighs/apricityui/element/ControlTextLayoutTest.java#L17)、[RichTextObjectTest](../common/src/test/java/com/sighs/apricityui/webapi/RichTextObjectTest.java#L256) | [InlineLayoutResult](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/InlineLayoutResult.java#L18)、[InlineContent](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/content/InlineContent.java#L182) |
| 滚动及定位 | [ScrollCommitTest](../common/src/test/java/com/sighs/apricityui/layout/ScrollCommitTest.java#L136)、[ScrollHitParityTest](../common/src/test/java/com/sighs/apricityui/event/ScrollHitParityTest.java)、[RootScrollTest](../common/src/test/java/com/sighs/apricityui/webapi/RootScrollTest.java) | [ScrollPositionTest](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/ScrollPositionTest.java#L84)、[ScrollMetrics](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/scroll/ScrollMetrics.java#L8) |
| 锚点浮层 | [TooltipTest](../common/src/test/java/com/sighs/apricityui/webapi/TooltipTest.java)、[ContextMenuTest](../common/src/test/java/com/sighs/apricityui/webapi/ContextMenuTest.java)、[AnchoredPanelTest](../common/src/test/java/com/sighs/apricityui/webapi/AnchoredPanelTest.java)、[ColorPickerPlacementTest](../common/src/test/java/com/sighs/apricityui/webapi/ColorPickerPlacementTest.java)、[SelectCompatibilityTest](../targets/neoforge-26.3/src/test/java/com/sighs/apricityui/webapi/SelectCompatibilityTest.java) | [AnchorPlacement](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/geometry/AnchorPlacement.java)、[AnchorPlacementTest](../targets/apricitylayout/src/test/java/com/sighs/apricitylayout/AnchorPlacementTest.java) |
| 检查器和滚动条 | [DevToolsController](../common/src/main/java/com/sighs/apricityui/dev/devtools/DevToolsController.java#L1456)、[ScrollGeometryTest](../common/src/test/java/com/sighs/apricityui/render/ScrollGeometryTest.java#L21) | [LayoutResult](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/geometry/LayoutResult.java#L18)、[ScrollMetrics](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/api/scroll/ScrollMetrics.java#L8) |
| 缓存与定位输入 | [LayoutState](../common/src/main/java/com/sighs/apricityui/layout/LayoutState.java#L311)、[GridLayoutTest](../common/src/test/java/com/sighs/apricityui/layout/GridLayoutTest.java#L165)、[AbsoluteContainingBlockTest](../common/src/test/java/com/sighs/apricityui/webapi/AbsoluteContainingBlockTest.java) | [TreeState](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/tree/TreeState.java#L276)、[GridLayout.absoluteArea](../targets/apricitylayout/src/main/java/com/sighs/apricitylayout/layout/grid/GridLayout.java#L1235) |
