# ApricityText

ApricityText（AT）是可独立使用的 Java 17 文字排版库。调用方提供文字、样式和字体测量方法，AT 负责找出完整字符、记录来源并计算尺寸。运行时只需要 Java 的 `java.base` 模块。

**AUI 已接入 AT。** 各游戏目标直接编译 AT 的源码和资源，普通版与 Lite 版均随包提供，玩家无需另装。独立库可以按固定宽度或逐行可用区域排版，在同一份结果上查询文字、图片、点击位置、光标、选区和删除范围，也可裁剪或限行显示省略号。接入细节见[技术设计](../../docs/text-engine-design.md#7-aui-接入与旧实现清理)。

## 从旧版 AUI 迁移

普通段落默认允许无法放下的长单词溢出。网址、编号和代码块需要在窄容器里折行时，可加以下样式。

```css
.code, .url { overflow-wrap: break-word; }
```

如果还希望 Flex、Grid 等容器能缩至一个完整字符宽，可用 `overflow-wrap: anywhere`。`word-wrap` 是同一属性的别名。`white-space: nowrap` 和 `pre` 仍然禁止自动换行。多行编辑控件默认允许长词折行。

Java 调用方可以继续使用带 `@Deprecated` 的旧入口。旧入口把 AT 的结果转成原有格式，AUI 只维护一套排版算法。新代码按需要读取下表中的结果。

| 需求 | 新入口 |
|---|---|
| AUI 单个元素的文字 | `Text.layout(element, Text.of(element))`，从 `LayoutResult` 读取尺寸、原文偏移和可见行 |
| 包含行内子节点、图片的段落 | `TextFlowGeometry.of(element)`，按段落和片段获取来源及位置 |
| 输入框值和提示文字 | 分别用 `controlLayout()` 和 `placeholderLayout()`。选择、复制和光标以实际值为准 |
| 独立 Java 应用 | 用 `Paragraph.plain(style, text)` 构造纯文本，或用下方的构建器组合富文本 |

布局结果不可变。窗口变化后保留逻辑选区，用新结果重新查询高亮矩形。需要完整原文时读取 `result.prepared().paragraph().text()`，绘制则取 `visibleLines()` 与截断标记。密码框的排版结果只包含掩码。

## 独立构建

在仓库根目录的 PowerShell 中，根据当前 JDK 选择一条命令。两条命令都只构建 AT。JDK 25 借用仓库中较新的 Gradle 启动脚本。

```powershell
# JDK 17 或 21
.\gradlew.bat -p targets/apricitytext clean build

# JDK 25
.\targets\neoforge-26.1\gradlew.bat -p targets/apricitytext clean build
```

构建会运行独立测试，在 `targets/apricitytext/build/libs/` 生成库和源码包。另一个 Java 项目只需引入 `apricitytext-0.1.0-SNAPSHOT.jar`。普通构建和测试使用随库保存的 Unicode 数据，无需 Python 或游戏环境。

## 从测量到点击、选区和截断

示例将 `a👩‍💻b` 拆在表情中间，用测试字体给每个完整字符分配 8 个逻辑像素。将以下代码保存为 UTF-8 的 `Demo.java`。

```java
import com.sighs.apricitytext.api.*;
import com.sighs.apricitytext.spi.FontMeasurer;
import java.util.List;

public class Demo {
    public static void main(String[] args) {
        FontMeasurer fonts = request -> {
            double[] x = new double[request.stops().size()];
            for (int i = 1; i < x.length; i++) x[i] = i * 8.0;
            return new MeasuredRun(new FontMetrics(8, 2, 10), x, true, List.of());
        };
        var style = new ParagraphStyle(new RunStyle(new FontKey("demo", 10)));
        var paragraph = Paragraph.builder(style)
                .text(1, "a👩")
                .text(2, "\u200D💻b")
                .build();
        try (var engine = TextEngine.open(fonts)) {
            var prepared = engine.prepare(paragraph);
            System.out.println(prepared.boundaries().edits());
            System.out.println(prepared.intrinsics());
            System.out.println(engine.measure(prepared, Constraints.width(0)));

            var wrap = new WrapStyle(WrapStyle.WhiteSpace.NORMAL,
                    WrapStyle.WordBreak.NORMAL, WrapStyle.OverflowWrap.BREAK_WORD);
            var numbered = Paragraph.builder(new ParagraphStyle(style.defaultStyle(), wrap))
                    .text(3, "aa   1234").text(4, "5678").build();
            var result = engine.layout(engine.prepare(numbered), Constraints.width(40));
            for (var line : result.lines()) {
                System.out.println(line.visibleStart() + ".." + line.visibleEnd() + " " + result.text(line));
            }
            var wider = engine.reflow(result, Constraints.width(88));
            System.out.println(wider.text(wider.lines().get(0)));

            var rich = Paragraph.builder(style.withAlignment(TextAlign.CENTER, 4))
                    .openSpan(10, null, new InlineEdges(2, 2))
                    .text(11, "ab").object(12, new InlineBox(12, 16)).closeSpan().build();
            var placed = engine.layout(engine.prepare(rich),
                    Constraints.areas((line, top, height) -> new LineArea(8, 60)));
            System.out.println(placed.lines().get(0).baseline());
            System.out.println(placed.objectsFor(12).get(0).bounds());
            System.out.println(placed.boxesFor(10).get(0).bounds());

            var emoji = engine.layout(prepared, Constraints.width(24));
            System.out.println(emoji.deletionRange(new Caret(6), DeleteDirection.BACKWARD));
            var hit = result.hitTest(40, 15, HitMode.NEAREST_CARET).orElseThrow();
            System.out.println(hit.caret());
            var selected = new Selection(new Caret(5), hit.caret());
            System.out.println(wider.selectionRects(selected.range()));

            var limited = engine.layout(result.prepared(), Constraints.width(40), DisplayOptions.ellipsis(2));
            var cut = limited.truncations().get(0);
            System.out.println(limited.text(limited.visibleLines().get(1)));
            System.out.println(cut.hidden());
            System.out.println(limited.selectAll().range());
        }
    }
}
```

把构建出的 JAR 和 `Demo.java` 放在同一目录，在该目录运行以下命令。

```powershell
$jar = 'apricitytext-0.1.0-SNAPSHOT.jar'
javac -encoding UTF-8 --release 17 -cp $jar Demo.java
java -cp ".;$jar" Demo
```

预期输出如下。

```text
{0, 1, 6, 7}
IntrinsicWidths[minContent=8.0, maxContent=24.0]
Measurement[width=8.0, height=30.0, lineCount=3]
0..2 aa
5..10 12345
10..13 678
aa 12345678
16.0
Rect[x=38.0, y=0.0, width=12.0, height=16.0]
Rect[x=20.0, y=8.0, width=32.0, height=10.0]
Range[start=1, end=6]
Caret[offset=10, affinity=UPSTREAM]
[Rect[x=24.0, y=0.0, width=40.0, height=10.0]]
1234
Range[start=9, end=13]
Range[start=0, end=13]
```

偏移量沿用 Java 字符串的 UTF-16 编号。表情占据原文的 `[1, 6)`，内部没有编辑停靠点。`paragraph.sourcesIn(new Range(1, 6))` 可以找回两个节点中的原文片段。可用宽度为零时，每个完整字符仍占 8 像素，因此会得到三行并溢出。

第二段宽 40 像素，每行可放 5 个字符。三个空格合并后，编号优先整体移到下一行。单独一行仍放不下时，`break-word` 才拆开编号。宽度增至 88 像素后，同一段原文可放进一行。

第三段有两个字母和一张图片。可用区域从 8 到 60，扣掉首行的 4 像素缩进后还剩 48 像素。标签左右边缘各占 2 像素，内容合计 32 像素，居中后标签从 20 开始。图片底边把基线撑到了 16，文字的上升高度是 8，所以文字从纵坐标 8 开始。图片有单独的矩形，可以超出文字背景。

最后几步演示编辑查询。光标在表情后按退格，AT 给出的删除范围是整个表情。点击编号第二行末尾，得到偏移 10，归属上一行末尾。选中的 `12345` 在加宽后移到第一行，仍可用同一个选区查询。限两行后，第二行绘制为 `1234…`。其中 `1234` 来自行片段，`…` 单独存放在 `cut.marker()` 中。全选仍包含原来的三个空格和完整编号。

## 点击、移动和选择

[LayoutResult](src/main/java/com/sighs/apricitytext/api/LayoutResult.java) 的查询只读取已排好的坐标。传入相对段落左上角的坐标，先由宿主扣除控件位置和滚动变换。行号从 0 开始。

| 目的 | 用法 |
|---|---|
| 识别点击的节点 | `hitTest(x, y, HitMode.CONTENT)` 返回命中的文字、图片或标签。点在空处或省略号上返回空。跨节点表情可用 `hit.fragment().sources()` 找到全部来源 |
| 点击定位和拖选 | `hitTest(x, y, HitMode.NEAREST_CARET)` 可吸附到行首、行尾或空行。使用 `hit.caret()` 保留换行归属。没有可用停靠点时结果为空 |
| 绘制光标 | `caretRect(caret)` 给出零宽矩形，宿主决定绘制粗细。`lineOf` 找可见行，`fullLineOf` 可查隐藏行。找不到时返回 -1 |
| 移动光标 | `previous`、`next`、`lineStart`、`lineEnd` 分别对应左、右、Home、End。连续上下移动时调用 `moveVertical(caret, delta, preferredX)`，向上取 -1，向下取 1，保留第一次移动前的横坐标 |
| 拖选或按住 Shift | 保存 `Selection(anchor, focus)`。用 `selection.extend(to)` 生成新选区，起点保持不变。重排后向新结果传入 `selection.range()` 查询 `selectionRects` |
| 退格和删除 | `deletionRange(caret, direction)` 或 `deletionRange(selection, direction)` 按原文编辑边界返回范围。内容修改、跨节点处理、事件和撤销由宿主完成 |

例如 `ab` 和 `cd` 自动折成两行。第一行末尾是 `new Caret(2, Caret.Affinity.UPSTREAM)`，第二行开头是 `new Caret(2)`。只保存整数 2 会丢失点击的行。需要空输入框和末尾换行后的光标时使用 `withEmptyLines(true)`。

## 完整内容和可见内容

`engine.layout(prepared, constraints, options)` 先排完整段落，再按 [DisplayOptions](src/main/java/com/sighs/apricitytext/api/DisplayOptions.java) 控制显示。`ALL` 保留全部内容。`clip(n)` 在逐行可用区域内裁剪，`ellipsis(n)` 为隐藏内容预留省略号位置。`n` 是最多显示的行数，0 表示不限行。单行标签搭配 `NOWRAP` 使用。输入框滚动时保留完整内容，由宿主裁剪滚动视口。

- 绘制时读取 `visibleMeasurement()`、`visibleLines()` 和 `truncations()`。每条截断记录有行号、隐藏原文范围和锚点。仅裁剪时 `marker()` 为空。存在标记时按其 `style()`、`bounds()` 和 `baseline()` 单独绘制。字体缺少 `…` 时，宿主可在 `hasGlyph` 返回 `false`，AT 会测量 `...`。
- 单纯裁剪允许同一个字符或图片只露出一部分。绘制时按片段矩形裁剪，原文仍按完整单位索引。可见范围用 `visibleRanges()`，高亮用 `selectionRects(range)`。省略号不占原文位置，也不产生选区。
- `measurement()`、`lines()`、`fullRange()` 和 `selectAll()` 保留完整内容。原文取 `result.prepared().paragraph().text()`。显式换行和行内对象分别用 U+2028 和 U+FFFC 表示，宿主按来源决定复制格式。`reflow` 保留显示策略，并按新宽度重新计算可见部分。

## 换行和原文位置

[WrapStyle](src/main/java/com/sighs/apricitytext/api/WrapStyle.java) 接收宿主已经算好的样式。段落默认使用 `normal`，过长的英文单词允许溢出。通过 `openSpan(id, wrap)` 和 `closeSpan()` 可覆盖一个范围的策略。只改变颜色时保留原有规则即可。

| 选项 | 效果 |
|---|---|
| `NORMAL`、`NOWRAP` | 合并空格、制表符和段内换行。后者禁止自动换行 |
| `PRE`、`PRE_WRAP` | 保留空白和换行。后者允许自动换行，行尾空格可以悬挂 |
| `PRE_LINE`、`BREAK_SPACES` | 前者合并空格并保留换行。后者保留每个空格的宽度，允许在其后换行 |
| `WordBreak.BREAK_ALL`、`KEEP_ALL` | 前者增加词内常规断点，后者限制中日韩文字内部的常规断点 |
| `OverflowWrap.BREAK_WORD`、`ANYWHERE` | 都可紧急断词，只有后者降低最小内容宽度。兼容值 `WordBreak.BREAK_WORD` 等效于正常断词加 `ANYWHERE` |
| `ParagraphStyle.withHyphenBreak(false)` | 关闭 `-` 与 `‐` 的首选断点，保留其他断词规则 |
| `ParagraphStyle.withEmptyLines(true)` | 为编辑器保留空值和最后一次强制换行后的空行。普通段落默认不保留这两种空行 |

显式 `hardBreak` 在六种模式中均强制换行。保留的制表符从本行起点按八个空格的间隔计算。CSS 解析和 `word-wrap` 别名的层叠由宿主负责。

[TextLine](src/main/java/com/sighs/apricitytext/api/TextLine.java) 的 `start` 到 `nextStart` 包含本行消费掉的原文空白和换行符，`visibleStart` 到 `visibleEnd` 对应实际显示部分。所有范围左闭右开。`width` 包含悬挂空白，`fitWidth` 记录断行时使用的宽度。用 `result.text(line)` 读取该行，用 `prepared.sourceRange(displayRange)` 反查原文。原文偏移落在合并后的空白或 CRLF 内时，`displayOffset(offset, false)` 和 `displayOffset(offset, true)` 分别取前后边界。

## 富文本、图片与逐行空间

坐标相对段落左上角，向右、向下为正，单位是逻辑像素。颜色、背景、透明度由宿主按来源 ID 保存。只改这些绘制属性时，可以直接读取同一份结果。

| 需求 | 调用与含义 |
|---|---|
| 混合字号和行高 | 为每段文字传入 `RunStyle`。行高为 0 时采用字体自然行高。同行各片段共享行基线，允许用 `VerticalAlign.raise(n)` 上移，负数表示下移 |
| 行内图片与控件 | `InlineBox(width, height)` 默认以底边为基线。四参数形式可指定从顶边向下量的基线和 `BASELINE`、`MIDDLE`、`TOP`、`BOTTOM` 或偏移。中线按段落字体的 x 高度计算，宿主省略该值时按上升与下降高度之和的一半估计 |
| 首行缩进和对齐 | `withAlignment(align, indent)` 只在第一视觉行扣除缩进。支持 `LEFT`、`RIGHT`、`CENTER`、`START`、`END`。方向决定逻辑起始边，双向文字视觉重排留到 P1 |
| 每行位置 | `line.area()` 给出缩进前的左右边界，`x()`、`top()`、`baseline()` 给出对齐后的起点、行顶和基线。行宽包括行内边缘，段落测量宽度计入首行缩进，高度包括向下避让的间隙 |
| 文字与对象 | `line.fragments()` 按顺序给出片段。用 `result.text(fragment)` 读显示内容，`sources()` 读全部原文来源，`objectsFor(id)` 读对象。绘制原点取 `originX()` 和 `baseline()`，`bounds()` 给出文字或对象的矩形 |
| 跨行背景 | `openSpan(id, wrap, edges)` 的第二项传 `null` 表示继承。水平边缘只在首尾占宽，垂直边缘只扩展背景。`boxesFor(id)` 逐行返回矩形，`SpanBox.fragments()` 是该行关联片段的下标范围 |

片段可以共享一次测量得到的 `run()`。按 `firstStop()` 与 `lastStop()` 读取对应的测量位置，宿主提供的字形跨越多个来源时，用 `fragment.owns(glyph)` 确认由哪个片段绘制。对象、制表符和零宽控制字符没有文字测量段。完整组合字符跨节点时只输出一个片段，所有来源都保留。

浮动避让使用 [LineAreaProvider](src/main/java/com/sighs/apricitytext/spi/LineAreaProvider.java)。行号从 0 开始，回调按行号、行顶和试算高度返回 `LineArea(left, right, nextY)`。高图片可能触发同一行的多次查询。下方没有更宽位置时省略第三项。可用空间变化后更新 `revision()`，再用新的约束调用 `reflow`。同一轮中途更改版本会使该次计算失败。

如果连第一个不可拆单元都放不下，AT 会尝试移到 `nextY`。遇到不前进的坐标或同一行已下移 256 次时，按当前空间排版并允许溢出。检查 `line.diagnostic()` 可以区分这两种情况。结果只保存每行实际区域和 `areaRevision()`，调用方自行保留重排所需的约束。

## 接口约定

- [Paragraph](src/main/java/com/sighs/apricitytext/api/Paragraph.java) 按顺序收集文字、嵌套范围、显式换行和行内对象。调用方为每段文字传入算好的度量样式，另行保存颜色等绘制属性。
- [BoundaryAnalyzer](src/main/java/com/sighs/apricitytext/spi/BoundaryAnalyzer.java) 可独立调用 `unicode17().analyze(text)` 查询字符、单词、断行、强制换行和编辑边界。也可用 `TextEngine.open(fonts, analyzer)` 显式替换分析器。
- [FontMeasurer](src/main/java/com/sighs/apricitytext/spi/FontMeasurer.java) 接收完整上下文与待测范围。`stops()` 从该范围的起点算起。返回数组从零开始，最后一个值是整段宽度，空范围也需返回零和字体高度。仅在任意合法切分都不改变字宽时将 `sliceSafe` 设为 `true`。只支持整串量宽的短文本可用 `fromWidths`，长文本应批量提供位置，避免反复测量前缀。
- [TextEngine](src/main/java/com/sighs/apricitytext/api/TextEngine.java) 通过 `prepare` 生成只读快照。用 `maxContent()` 查询自然尺寸，`minContent()` 查询最小内容尺寸，`width(n)` 按实际宽度试算。修改宽度可复用该快照。字体更新后递增 `revision()`，再次调用 `engine.measure` 会重测。旧快照的直接读数保持不变，需要长期复用新结果时重新调用 `prepare`。使用结束后关闭引擎。

## 维护 Unicode 数据

默认实现固定使用 Unicode 17.0.0。[生成器](tools/generate_unicode.py) 用 Python 3 标准库读取 10 份输入，逐一验证[校验清单](tools/unicode-17.0.0.sha256)，再生成运行时属性表和三组压缩测试样例。在仓库根目录按数据来源选择一条命令。

```powershell
# 从 Unicode 官方站点获取输入
python targets/apricitytext/tools/generate_unicode.py

# 使用已解压的本地 UCD 目录，保留 auxiliary、emoji、extracted 子目录
python targets/apricitytext/tools/generate_unicode.py --ucd C:\data\ucd
```

更新版本时同步检查生成器、清单、Java 规则和版本号、测试样例数及[数据许可](src/main/resources/META-INF/LICENSE-UNICODE.txt)。重新生成后，在三个 JDK 上分别运行独立构建。运行时属性表和许可随 JAR 发布，测试样例仅供测试使用。
