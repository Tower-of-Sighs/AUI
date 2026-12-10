# t18-compixel-light · CompixelUI 浅色像素主题

这是一套把 **CompixelUI 0.3.0 / OreUI light** 的界面语言搬进 AUI 的独立基主题：

- 浅灰画布、灰色凹槽、亮灰凸起面板，主操作是 OreUI light 的绿色；
- 永久 UI 全部直角，层级来自黑色外壳、实色内高光和底部压边；
- 不使用贴图堆砌质感，控件由 CSS 实色矩形、硬边和像素几何组成；
- 使用原版 Compixel 字体，兼顾 Monocraft 拉丁像素字与 GNU Unifont 中文字形；
- 交互短促、明确：按钮按下真实下沉，禁用不会被悬停或按下状态击穿。

主题 ID：`t18-compixel-light`，作用域类：`.t18-compixel-light-theme`，入口：
`apricityui/theme/t18-compixel-light/t18-compixel-light.css`。

参考来源为 CompixelUI `0.3.0` 分支的固定提交
`923b0e682939663f75b6c4cc87184ae16913f641`，以及本地 light 组件预览。
这是一个**自包含基主题**：不 import t17、不挂 `baseScope`、不跨目录引用 t17 的字体；
字体与许可证复制在本目录的 `fonts/` 和 `licenses/`。

---

## 1. 什么时候使用

适用于 Minecraft 模组配置页、游戏内工具、物品与数据管理界面，以及需要清晰像素 GUI 的浅色面板。

生成或修改界面时：

1. 优先复用本主题的 token、组件类和几何规则，其次才做创意延展。
2. 新组件必须与按钮、输入框、列表和面板共用同一套浅色深度语言。
3. 遇到冲突时，以“硬性规则”和 AUI `theme-spec.md` 为最高优先级。
4. 输出前检查颜色、字体、尺寸、焦点、禁用、展开和选中状态，避免漂移成通用网页卡片风或 t17 深色风。

---

## 2. 接入

```html
<link rel="stylesheet" href="/apricityui/theme/t18-compixel-light/t18-compixel-light.css">
<body class="t18-compixel-light-theme" style="background-color: var(--canvas)">
```

页面自己铺 `--canvas`。主题根块刻意不设置 `background`，因此 HUD 可以只挂作用域类并保持游戏画面透明：

```html
<body class="t18-compixel-light-theme">
```

Java 内置切换器会扫描 `theme/` 下所有 `t` 开头且包含同名 CSS 的目录。
预览台 `t00-example.html` 已登记本主题，可直接切换验收。不要在页面或样式里额外加载 t17。

---

## 3. 硬性规则

违反以下规则，就不再是 Compixel light：

1. **2px 像素网格**。布局尺寸、描边和间距优先使用 2 的倍数；选中条允许 3px，对应上游 1.5dp。
2. **永久 UI 零圆角**。按钮、输入、卡片、标签、槽位、开关和单选都不能改成圆形或胶囊形。
3. **临时浮层是例外**。menu、dropdown、tooltip、toast 可使用 4px 圆角和 4px 黑色约 10% 的硬偏移阴影；modal / drawer 保持直角。
4. **禁止模糊阴影和外发光**。层级来自外壳、内沿、凹槽和底部 ledge，不来自模糊。
5. **禁止装饰性渐变**。CSS `linear-gradient` 只能绘制不混合的实色线、边和压边，不能形成色彩过渡。
6. **四级表面必须成立**：页面/面板 `#C6C6C6`、凹槽 `#B0B0B0`、凸起 `#D4D4D4`、选中 `#E2E2E2`。不要把所有面板压成同一灰度。
7. **键帽必须有结构**。标准按钮是 2px 黑外壳、2px 实色内沿、4px 底部压边，不是“绿底加边框”。
8. **按下必须下沉**。键帽内容向下移动，压边减弱；保持外盒尺寸和总 padding 不变，不得推动周围布局。
9. **输入是凹槽，不是凸起按钮**。使用 `--field`、顶部暗线 `--divider` 和底部亮线 `--well-light`；focus/error 使用闭合环。
10. **浅色面正文用 `--ink`**。`strong` 也是 `#222222`；白字只用于绿色、危险、警告等实心彩色面，不要沿用 t17 的白字标题。
11. **Compixel 字体不可随意替换**。正文、标题和表单统一 `--font-body` / `--font-display`，代码使用 `--font-mono`。
12. **AUI 的 `--green` 在这里就是绿色主操作色**，与 `--primary` 建立别名，避免漂移：

    ```css
    --primary: #3A8026;
    --green: var(--primary);
    ```

13. **焦点必须用 `outline`**。键帽按钮和键帽式下拉用白色 `#FFFFFF` 外环；扁平控件、输入、tabs、复选、单选、滑杆、槽位用绿色 `#3A8026`。不要用蓝色，也不要全局改“深色焦点”。
14. **禁用态必须赢过 hover/active**。同时覆盖 `[disabled]`、`.disabled`、`[aria-disabled="true"]` 及其交互状态，包括伪元素。
15. **禁用不是整体半透明**。使用独立的禁用面、边和文字 token，保留像素层级。
16. **状态必须有形状反馈**。选中勾、箭头旋转、开关位移和加载动画不能只靠颜色变化。
17. **不从截图裁材质**。不要引入按钮 PNG、面板纹理、摄影图、玻璃拟态或装饰性插画。

---

## 4. 色板

### 4.1 表面与文字

| token | 值 | 用途 |
| --- | --- | --- |
| `--canvas` / `--panel` | `#C6C6C6` | 页面、窗口外壳、侧栏、面板 |
| `--surface` / `--raised` / `--secondary` | `#D4D4D4` / `#D4D4D4` / `#D8D8D8` | 凸起卡片、普通按钮 |
| `--surface-deep` / `--field` | `#B0B0B0` | 输入、表格底、内容凹槽、代码块 |
| `--header-surface` | `#C2C2C2` | 卡片标题、表头 |
| `--surface-hover` | `#E2E2E2` | 行选中、标签激活 |
| `--surface-soft` | `#E0E0E0` | 行 hover、较亮凸起面、骨架扫光 |
| `--surface-active` | `#B8B8B8` | 中性按钮按下、凹槽 hover |
| `--edge` | `#2B2B2B` | 最外层像素黑框 |
| `--divider` | `#6A6A6A` | 细分隔线、凹槽顶部暗线 |
| `--border` / `--edge-light` | `#8B8B8B` | 描边按钮、内沿和弱边框 |
| `--panel-rim` | `rgba(255,255,255,.40)` | 面板内侧白色柔沿 |
| `--panel-ledge` | `#555555` | 面板底部 4px 压边 |
| `--well-light` | `#EFEFEF` | 凹槽底部反光 |
| `--rim` | `#EFEFEF` | 槽位/控件内沿 |
| `--ink` | `#222222` | 主文字、strong |
| `--ink-muted` | `#404040` | 次要文字 |
| `--ink-faint` | `#5A5A5A` | 占位与辅助说明 |
| `--ink-disabled` | `#5E5E5E` | 禁用文字 |
| `--focus` / `--indicator` | `#3A8026` | 焦点、选中指示 |
| `--link` / `--link-hover` | `#3A8026` / `#316F20` | 上游链接 token；正文链接和面包屑实际使用 `--link-hover` |

浅色主题不是“把深色值反相”。`#C6C6C6` 是面板，`#B0B0B0` 是更深的凹槽，
`#D4D4D4` 是更亮的凸起，`#E2E2E2` 是选中。四者必须同时存在。

### 4.2 主操作与状态

| 角色 | 面色 | 悬停 | 按下 | 暗压边 | 顶高光 | 字色 |
| --- | --- | --- | --- | --- | --- | --- |
| Primary | `#3A8026` | `#316F20` | `#295E1A` | `#1E4713` | `#699E59` | `#FFFFFF` |
| Secondary | `#D8D8D8` | `#E6E6E6` | `#BDBDBD` | `#707070` | `#EFEFEF` | `#222222` |
| Danger | `#B33B40` | `#9C3035` | `#85262B` | `#5E1A1E` | `#C26266` | `#FFFFFF` |
| Warning | `#B47E14` | `#9E6E10` | `#8A5E0C` | `#634308` | `#CFA146` | `#FFFFFF` |

**Primary / Danger / Warning 的 hover 都是变暗**，不能沿用 t17 的变亮色。
实心 CTA 保留白字和各自 edge 色硬文字阴影，包括 Warning；不要擅自改成深字。

信息、成功、警告、危险：

```text
--info:    #245EA8   --info-container:    #D0DCE8   --on-info-container:    #174178
--success: #2E7D32   --success-container: #D2E3D4   --on-success-container: #195220
--warning: #B47E14   --warning-container: #E6DAC0   --on-warning-container: #5E4306
--danger:  #B33B40   --danger-container:  #E8CCCC   --on-danger-container:  #8F1F26
```

浅色面的语义正文优先使用 `--on-*-container`，不要拿实心状态色当正文色。
Outlined / Ghost 的选中态使用 `--primary-container: #D5E2D2` 和
`--on-primary-container: #1F4D14`，与实心 Primary 按钮区分。

### 4.3 开关、滑杆、槽位、滚动条

```text
--switch-track:          #8C8C8C
--switch-track-light:    #A8A8A8
--switch-off-glyph:      #2B2B2B
--switch-thumb:          #D8D8D8
--switch-thumb-hover:    #E6E6E6
--switch-thumb-highlight:#EFEFEF
--switch-thumb-ledge:    #707070
--switch-thumb-pressed:  #C6C6C6

--slot:        #9A9CA6   --slot-grid:   #C2C4CC
--slot-edge:   #7E808A   --slot-rim:    #EFEFEF
--slot-marked: #8C9791   --slot-hover: #A2A2A2
--slot-hover-edge: #3A8026

--scrollbar-track: #9E9E9E
--scrollbar-thumb: #6E6E6E
```

槽位保留冷蓝灰 `#9A9CA6`，格线 `#C2C4CC` 比槽体更亮；不要机械改成绿色。
`slot-count` 按上游仍为白字，阴影 `#3F3F3F`。

### 4.4 禁用、浮层与选区

```text
--disabled-background: #C6C6C6
--disabled-border:     #6C6C6C
--disabled-shadow:     #A8A8A8
--disabled-foreground: #5E5E5E

--overlay:        rgba(0,0,0,.48)          /* modal scrim */
--overlay-soft:   rgba(0,0,0,.28)          /* drawer / sidebar */
--overlay-light:  rgba(164,164,164,.72)    /* loading backdrop */

--selection-background: rgba(58,128,38,.40)
```

加载遮罩是浅灰半透明，不能继续用 t17 的深蓝遮罩；模态 scrim 才使用黑色半透明。
禁用按钮、输入、开关、复选、滑杆、列表项都使用上面的四个 `--disabled-*`，不要写 `opacity: .5`。

---

## 5. 几何、字体与动效

### 5.1 尺寸阶梯

上游 1dp 在本主题中约等于 2 CSS px：

| 元素 | 尺寸 |
| --- | --- |
| 标准按钮 / 下拉 | 40px 高 |
| 小按钮 | 30px 高 |
| 图标按钮 | 36×36px |
| 输入框 | 最小 32px 高 |
| 复选框 | 22×22px |
| 开关 | 56×30px，轨道 56×26px，拇指 30×30px |
| 滑杆 | 28px 高，12px 外轨，28×28px 方形拇指 |
| 进度条 | 12px 高 |
| 槽位 | 32×32px，4px 间距，即 36px 节距 |
| 滚动条 | 12px，直角 |
| 面板正文 | 16px 内边距，窄屏 12px |

基础间距使用 `--space-1` 到 `--space-5`：4 / 8 / 16 / 24 / 32px。
组件内部常用 2 / 4 / 8 / 12 / 16px，避免任意 5px、7px、15px 等脱离像素网格的布局尺寸。

### 5.2 字体与文字层级

```css
--font-body: Compixel, "Microsoft YaHei", "Noto Sans SC", "PingFang SC", sans-serif;
--font-display: Compixel, "Microsoft YaHei", "Noto Sans SC", "PingFang SC", sans-serif;
--font-mono: Compixel, "Cascadia Mono", Consolas, "Microsoft YaHei", monospace;
```

- 正文默认 18px，小字 14px，标题 22–34px；窄屏正文可降为 16px。
- 标题使用正常字重，不用现代网页式超粗标题、大字距或全大写 eyebrow。
- 浅色面正文、标题、`strong` 一律 `--ink`，**没有白色 strong**。
- Primary / Danger / Warning 实心按钮允许 2px 同色暗部硬文字阴影；普通按钮不加。
- 字体来自上游 Compixel.ttf，修改或再分发时必须保留 `licenses/` 中的 OFL 声明。

### 5.3 动效

- 普通颜色过渡约 90ms，不添加弹簧、回弹、缩放入场或漂浮动画。
- spinner 使用 `steps(4, end)` 的方块旋转；扫光只移动实色块，不做模糊光带。
- 主机设置 `data-motion="reduced"` 时必须关闭动画和过渡。
- 游戏反馈依赖位置、形状和实色变化，而不是网页式柔和淡入。

---

## 6. 组件速查

最小标记遵循 `theme-spec.md`。扩展页面时优先复用下列结构：

| 组件 | Compixel light 的样式与行为 |
| --- | --- |
| `.button` | 默认 Primary 绿色键帽；hover 变暗 `#316F20`，active 使用 `#295E1A` 并下沉 |
| `.button-secondary` / `.button-normal` | 浅灰 `#D8D8D8` 键帽，深字，无文字阴影；hover 变亮 |
| `.button-tertiary` / `.button-ghost` | 描边或纯文字；选中为浅绿容器和深绿文字 |
| `.button-danger` / `.button-warning` | 使用各自完整的面、亮边、压边和暗色状态；白字 |
| `.icon-button` | 36px 浅灰键帽，保持正方形 |
| `.card` | `--surface` 亮灰凸起面；`.panel` / `.modal` / `.drawer` 使用 `--panel` |
| `.card-header` / `.panel-header` | `#C2C2C2` 标题面、2px 暗分隔和黑色外壳 |
| `.form-input` / `.form-textarea` | 32px `#B0B0B0` 凹槽；focus 绿环，invalid 红环，不加凸起 ledge |
| `.dropdown-label` | 40px 浅灰键帽；展开时箭头旋转，菜单限高 240px 并滚动 |
| `.checkbox` | 22px 方块；未选 `#D8D8D8/#EFEFEF`，选中绿底白勾；mixed 是白色横杠 |
| `.radio` | 旋转 45° 的像素菱形，选中为绿色菱形和白色方心，禁止圆形 |
| `.switch` | 56×30px，`#8C8C8C` 轨道与几何 I/O，`#D8D8D8` 键帽拇指；开启右移 26px |
| `.slider` | 12px 轨道、绿色填充和 28px 浅灰方形键帽；`--value` 同时驱动填充与位置 |
| `.progress` | 12px 凹槽，实色语义填充和 2px 顶部亮线；标签使用深字 |
| `.table` | 真实 table；`#C2C2C2` 表头、`#B0B0B0/#A8A8A8` 斑马行 |
| `.tab.active` | `#E2E2E2` 激活面、三边细框、4px 绿色底条；垂直 tabs 改为左条 |
| 列表 / 菜单 / 树 / 导航 | 激活为 `--surface-hover` 和 3px 左绿条，不用胶囊背景 |
| `.badge` / `.tag` | 直角实色语义块；outlined tag 使用透明底、语义描边和深色字 |
| `.alert` / `.banner` / `.toast` | 浅语义 container、同色边框和 4px 内嵌左强调条 |
| `.tooltip-content` | 160–240px 可读宽度，短触发器不能把气泡压窄；浅色浮层 |
| `.slot` | 32px 冷蓝灰深井、亮格线和白色内沿；hover/active 使用绿色闭合环 |
| `.spinner` / `.skeleton` | 方块步进旋转或实色扫描，无圆形发光加载器 |
| `.code-block` | `#B0B0B0` 浅灰底、`#222222` 字、2px 黑边 |
| 稀有度 | common 深灰、uncommon 深绿、rare 深蓝、epic 深红 |

典型组合：

```html
<div class="panel">
  <div class="panel-header">Graphics Settings</div>
  <div class="panel-body">
    <div class="settings-list">
      <div class="settings-row">
        <span class="settings-label">Render Distance</span>
        <span class="settings-control">
          <span class="slider" style="--value: 64%"></span>
          <span class="slider-value">16</span>
        </span>
      </div>
      <div class="settings-row">
        <span class="settings-label">VSync</span>
        <span class="switch on" aria-checked="true"></span>
      </div>
    </div>
    <div class="cluster mt-3">
      <button class="button button-primary">Apply</button>
      <button class="button button-secondary">Cancel</button>
    </div>
  </div>
</div>
```

---

## 7. 状态与 AUI 钩子

### 7.1 Hover / 按下

- Primary、Danger、Warning：hover 变暗，pressed 更深；不要反向。
- Secondary、浅灰键帽：hover 变亮 `#E6E6E6`，pressed `#BDBDBD`。
- 行、菜单、树、tabs：hover 使用 `#E0E0E0`，selected 使用 `#E2E2E2`，激活再叠加 3px 绿色左条或 4px 绿色底线。
- 按钮 active 只重分配上下 padding（`2/6 → 6/2`），总高度保持 40px。
- 禁止用位移推动布局；`transform` 只允许用于滑块居中、箭头旋转和加载动画。

### 7.2 选中 / 展开

需要同时支持的 AUI 钩子：

```text
:checked / [checked] / [aria-checked="true"] / [data-state="on"] / .on
.active / [aria-selected="true"] / [data-state="active"]
.open / .show / [data-state="open"] / [aria-expanded="true"] / details[open]
.selected
```

- 开关、复选、单选不能只换颜色：开关要移动拇指，复选要出现勾，单选要保持菱形方心。
- dropdown 展开时箭头转向并显示勾选项；tooltip 支持四方向、hover、focus-within 和显式 open。
- modal、drawer、sidebar、toast、loading-mask 的显示/隐藏钩子要成对覆盖；遮罩必须是真元素。

### 7.3 焦点

- 键帽按钮、图标按钮、分页、步进、分裂按钮、侧栏按钮、dropdown-label：
  `outline: 2px solid #FFFFFF`，`outline-offset: 0`。
- 扁平按钮（`.button-tertiary` / `.button-ghost`）、输入、tabs、菜单、列表、树、设置行、
  复选、单选、开关、滑杆、槽位、关闭按钮：
  `outline: 2px solid #3A8026`，整行控件可用 `-2px` 内嵌。
- 白环在浅底上依靠相邻的 2px 黑外壳与零 offset 保持可辨；不要为了“显眼”改成蓝色。
- 不使用 `outline: none`，也不要用 `box-shadow` 代替焦点环。

### 7.4 禁用

- 按钮：`#C6C6C6` 面、`#6C6C6C` 边、`#A8A8A8` 压边、`#5E5E5E` 字，无文字阴影。
- 输入：`#C6C6C6` 面、`#6C6C6C` 边/内沿、`#5E5E5E` 字；hover/focus 前后逐字段一致。
- 开关/复选/单选/滑杆：宿主和伪元素都要覆盖 disabled 与 `:hover/:active`；勾、箭头、拇指保持透明背景或明确的禁用填充。
- 禁用态不能靠降低整块 opacity，否则像素层级会糊成一片。

---

## 8. 定制与派生

### 8.1 只换色

修改根作用域 token，不在每个组件里写一套新颜色。Primary 改色时必须同步调整：

```text
--primary
--green（保持别名）
--primary-hover
--primary-pressed
--primary-edge
--primary-highlight
--primary-container
--on-primary-container
```

同时检查 `--green*` 契约别名、进度、开关、复选、滑杆和选中指示，避免只改按钮。

### 8.2 新凸起控件

沿用现有键帽变量，不复制一套随意阴影：

```css
.t18-compixel-light-theme .machine-action {
  --btn-fill: var(--secondary);
  --btn-hover: var(--secondary-hover);
  --btn-active: var(--secondary-pressed);
  --btn-edge: var(--edge);
  --btn-highlight: var(--secondary-highlight);
  --btn-ledge: var(--secondary-edge);
  --btn-ink: var(--on-secondary);
}
```

实际绘制应复用按钮规则或提取共同基类：2px 外壳、2px 内沿、4px ledge。
不要改成 `border-radius: 8px; box-shadow: 0 8px 24px ...`。

### 8.3 新凹槽

```css
.t18-compixel-light-theme .machine-well {
  padding: 8px 12px;
  color: var(--ink);
  background-color: var(--field);
  box-shadow: inset 0 2px 0 var(--divider), inset 0 -2px 0 var(--well-light);
}
```

需要选中或聚焦时添加闭合 `outline`，不要把它做成凸起卡片。

### 8.4 新语义容器

同时定义面色、容器色和容器上的文字色。浅色容器必须配深字：

```css
.t18-compixel-light-theme .machine-notice {
  color: var(--on-info-container);
  border: 2px solid var(--info);
  background-color: var(--info-container);
  box-shadow: inset 4px 0 0 var(--info);
}
```

### 8.5 派生新主题

复制样式表 → 全文替换作用域类与 keyframes 前缀 → 先只改 token 值跑通 →
再改结构和层级。不要在本主题上叠加 t17 的深色 token、蓝色焦点或白色 strong。

---

## 9. 响应式、动效与可访问性

- 断点沿用 900px / 560px；320px 视口不得出现页面级横向溢出，表格和槽位组自身可滚动。
- 窄屏下容器 padding 降为 12px，`split` 改纵向，navbar 改纵向，inventory 从 9 列降为 6/4 列。
- 正文行高约 1.35；中文使用 Compixel 自带 CJK 字形，回退到微软雅黑/Noto Sans SC。
- 颜色不是唯一状态提示：保留勾、箭头、位置、边框和文字。
- 正文链接和面包屑文字使用上游 `linkHover` `#316F20`（在 `#C6C6C6` 上约 3.59:1）；
  悬停/按下改用 `linkPressed` `#295E1A`。`--link` / `--primary` / `--indicator` 仍保留上游
  `#3A8026`，不修改按钮与指示器。
- slot-count 按上游保留白字 + `#3F3F3F` 硬阴影（白字对槽位约 2.73:1，依靠阴影和物品语境可辨）。
- reduced-motion：`[data-motion="reduced"]` 和 `prefers-reduced-motion` 都要关闭动画/过渡。

---

## 10. AUI 引擎注意事项

| 问题 | 本主题的做法 |
| --- | --- |
| 根块铺背景会污染 HUD | 页面自己写 `background-color: var(--canvas)` |
| 选择器泄漏到其他主题 | 每条规则都以 `.t18-compixel-light-theme` 开头，包括 `@media` 内 |
| 实色边被误写成渐变 | `linear-gradient` 只画同色矩形条带，不使用多色过渡 |
| 按钮 active 改 padding 导致跳动 | 上下 padding 只重新分配，总和不变；禁用态恢复原始分配 |
| 禁用被 hover 击穿 | 对宿主和伪元素分别覆盖 disabled + hover/active |
| 箭头、勾被禁用背景填成色块 | 标记保持透明背景，只改 `border-color` 或必要的几何填充 |
| tooltip 被短按钮压窄 | `min-width: 160px; max-width: 240px`，窄屏适当收窄 |
| 表格被 Flex/Grid 模拟 | 使用真实 table、共享列和 `.table-wrap` 横向滚动 |
| 原生控件与像素皮肤不一致 | 原生 `.choice` 提供尺寸和 `accent-color`；完整像素外观使用 `.checkbox` / `.radio` / `.dropdown` |
| `prefers-reduced-motion` 引擎支持有限 | 同时提供 `[data-motion="reduced"]` 兜底 |
| 图片缩放模糊 | 若页面新增像素图，在承载元素上设置 `image-rendering: pixelated` |
| 阴影模糊 | 只用 `inset` 实色边和 `Npx Npx 0` 硬偏移，禁止 blur |
| 焦点环不可见 | 键帽白环用 `outline-offset: 0` 贴着黑色外壳；扁平控件用绿色环 |

---

## 11. Do / Don't

### Do

- 用 `#C6C6C6 → #B0B0B0 → #D4D4D4 → #E2E2E2` 表达面板、凹槽、凸起、选中。
- 用 2px 黑外壳 + 2px 内高光 + 4px 底部 ledge 表达键帽。
- 用 `--on-*-container` 深字表达浅色语义容器。
- 用绿色 `#3A8026` 表达 Primary、焦点、选中条和指示器。
- 用 Compixel 字体、14/18/22/28px 阶梯和短促的 90ms 颜色过渡。
- 用 `outline` 画焦点，用真实复选框/开关/滑杆的内部几何传达状态。

### Don't

- 不要沿用 t17 的蓝灰画布、白色 strong、蓝色焦点、深色遮罩或变亮 hover。
- 不要把永久 UI 做成圆角、胶囊、玻璃拟态或模糊投影。
- 不要把 `--green` 误读成“必须用 Ore 默认绿”：本主题的 Primary 就是 `#3A8026`。
- 不要把浅色面板做成纯白网页卡片；面板是 `#C6C6C6`，凸起才是 `#D4D4D4`。
- 不要把禁用态统一写成 `opacity: .5`。
- 不要用单侧粗边框替代键帽结构，除非是上游明确允许的列表/导航选中条。

---

## 12. 生成后自检清单

### 风格

- [ ] 一眼能识别为 CompixelUI light，而不是通用浅色后台、终端风或 t17 深色主题。
- [ ] 画布 `#C6C6C6`、凹槽 `#B0B0B0`、凸起 `#D4D4D4`、选中 `#E2E2E2` 四级表面同时存在。
- [ ] 永久 UI 全部直角；只有 menu/dropdown/tooltip/toast 允许 4px 圆角。
- [ ] 没有模糊阴影、外发光、玻璃拟态、装饰性渐变和截图裁片。
- [ ] 键帽有黑框、实色内沿和底部 ledge；输入保持凹槽。
- [ ] 全文使用 Compixel 字体，`strong` 是 `#222222`，标题没有现代网页式超粗字重和大字距。

### 交互

- [ ] Primary hover `#316F20`、pressed `#295E1A`；Danger/Warning 同样变暗。
- [ ] Secondary hover `#E6E6E6`、pressed `#BDBDBD`。
- [ ] 按钮按下保持 40px 外盒高度，不推动周围布局。
- [ ] 开关、复选、单选、滑杆、tabs、列表和槽位都有清晰选中态。
- [ ] dropdown、tooltip、drawer、toast、accordion、tree 的展开状态和内部标记正确。
- [ ] 禁用宿主及伪元素在 hover/active 前后保持一致。
- [ ] 键帽白环、扁平控件绿环均使用 `outline`；没有蓝色焦点。
- [ ] reduced-motion 下没有必需动画。

### 布局与可读性

- [ ] 320 / 390 / 1440px 视口无横向页面溢出，表格和槽位组自身可滚动。
- [ ] 浅色容器上的文字使用 `--on-*-container`，不是低对比度实心状态色。
- [ ] `slot-count` 使用白字 + `#3F3F3F` 阴影；`code-block` 是 `#B0B0B0` 底 + `#222222` 字。
- [ ] 颜色不是唯一状态提示，仍有勾、箭头、位置、边框或文字反馈。
- [ ] 新选择器全部限定在 `.t18-compixel-light-theme` 下。
- [ ] 修改字体或引入上游资源时，许可证仍随主题一起分发。

---

## 13. 参考与许可

- 上游仓库：`https://github.com/Frostbite-time/CompixelUI`
- 固定版本：`923b0e682939663f75b6c4cc87184ae16913f641`
- 颜色：`module/ui-ore/src/main/kotlin/dev/compixel/ui/ore/theme/OreColors.kt`
- 绘制原语：`module/ui-ore/src/main/kotlin/dev/compixel/ui/ore/internal/OreFrame.kt`
- 尺寸：`module/ui-ore/src/main/kotlin/dev/compixel/ui/ore/theme/OreMetrics.kt`
- 字体：`module/ui-ore/src/main/xzResources/dev/compixel/ui/ore/Compixel.ttf`

本主题未打包上游 SVG、PNG 或截图裁片。随附的 Compixel 字体使用 SIL OFL 1.1；
上游项目 MIT 与字体完整许可证保存在 `licenses/`，派生和再分发时不得移除。
