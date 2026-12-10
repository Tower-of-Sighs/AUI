# t17-compixel-dark · CompixelUI 深色素像素主题

这是一套把 **CompixelUI 0.3.0 / OreUI dark** 的界面语言搬进 AUI 的主题：

- 蓝灰画布、深色凹槽、灰色凸起面板，主操作使用低饱和蓝；
- 永久 UI 全部直角，依靠黑色外壳、实色高光和底部压边表达层级；
- 不使用贴图堆砌质感，控件由 CSS 实色矩形、硬边和像素几何组成；
- 使用原版 Compixel 字体，兼顾 Monocraft 拉丁像素字与 GNU Unifont 中文字形；
- 交互必须短促、明确，按钮按下会真实下沉，禁用不会被悬停或按下状态击穿。

主题 ID：`t17-compixel-dark`，作用域类：`.t17-compixel-dark-theme`，入口：
`apricityui/theme/t17-compixel-dark/t17-compixel-dark.css`。

参考来源为 CompixelUI `0.3.0` 分支的固定提交
`923b0e682939663f75b6c4cc87184ae16913f641`，以及本地 dark 组件预览。
字体与许可证位于本目录的 `fonts/` 和 `licenses/`。

---

## 1. 什么时候使用

适用于 Minecraft 模组配置页、游戏内工具、物品与数据管理界面，以及需要清晰像素 GUI 的深色面板。

生成或修改界面时：

1. 优先复用本主题的 token、组件类和几何规则，其次才做创意延展。
2. 新组件必须与按钮、输入框、列表和面板共用同一套深度语言。
3. 遇到冲突时，以“硬性规则”和 AUI `theme-spec.md` 为最高优先级。
4. 输出前检查颜色、字体、尺寸、焦点、禁用、展开和选中状态，避免漂移成通用网页卡片风。

---

## 2. 接入

```html
<link rel="stylesheet" href="/apricityui/theme/t17-compixel-dark/t17-compixel-dark.css">
<body class="t17-compixel-dark-theme" style="background-color: var(--canvas)">
```

页面自己铺 `--canvas`。主题根块刻意不设置 `background`，因此 HUD 可以只挂作用域类并保持游戏画面透明：

```html
<body class="t17-compixel-dark-theme">
```

Java 内置切换器会扫描 `theme/` 下所有 `t` 开头且包含同名 CSS 的目录。
预览台 `t00-example.html` 已登记本主题，可直接切换验收。

---

## 3. 硬性规则

违反以下规则，就不再是 Compixel dark：

1. **2px 像素网格**。布局尺寸、描边和间距优先使用 2 的倍数；选中条允许 3px，对应上游 1.5dp。
2. **永久 UI 零圆角**。按钮、输入、卡片、标签、槽位、开关和单选都不能改成圆形或胶囊形。
3. **临时浮层是例外**。menu、dropdown、tooltip、toast 可使用 4px 圆角和 4px 硬偏移阴影。
4. **禁止模糊阴影和外发光**。层级来自外壳、内沿、凹槽和底部 ledge，不来自模糊。
5. **禁止装饰性渐变**。CSS `linear-gradient` 只能绘制不混合的实色线、边和压边，不能形成色彩过渡。
6. **键帽必须有结构**。标准按钮是 2px 黑外壳、2px 实色内沿、4px 底部压边，不是“蓝底加边框”。
7. **按下必须下沉**。键帽内容向下移动，压边减弱；保持外盒尺寸和总 padding 不变，不得推动周围布局。
8. **输入是凹槽，不是凸起按钮**。使用 `--field`、顶部暗线和底部亮线；focus/error 使用闭合环。
9. **Compixel 字体不可随意替换**。正文、标题和表单统一 `--font-body` / `--font-display`，代码使用 `--font-mono`。
10. **主操作蓝对应 `--primary`，同时映射到 AUI 契约色 `--green`**。不要因为变量名叫 green 就改成绿色。
11. **焦点必须用 `outline`**。键帽控件用白色外环，平面控件和输入用 `--focus` 蓝环；不要 `outline: none`。
12. **禁用态必须赢过 hover/active**。同时覆盖 `[disabled]`、`.disabled`、`[aria-disabled="true"]` 及其交互状态，包括伪元素。
13. **禁用不是整体半透明**。使用独立的禁用面、边和文字 token，保留像素层级。
14. **状态必须有形状反馈**。选中勾、箭头旋转、开关位移和加载动画不能只靠颜色变化。
15. **不从截图裁材质**。不要引入按钮 PNG、面板纹理、摄影图、玻璃拟态或装饰性插画。

---

## 4. 色板

### 4.1 表面与文字

| token | 值 | 用途 |
| --- | --- | --- |
| `--canvas` / `--panel` | `#2D2F3C` | 页面、窗口外壳、侧栏 |
| `--surface` / `--raised` / `--secondary` | `#42434B` | 凸起卡片、普通按钮 |
| `--surface-deep` / `--field` | `#242631` | 输入、表格底、内容凹槽 |
| `--surface-hover` | `#383B4D` | 行选中、标签激活、悬停面 |
| `--surface-active` | `#353743` | 中性按钮按下 |
| `--surface-soft` | `#4E505B` | 中性悬停、较亮凸起面 |
| `--header-surface` | `#2B2E3A` | 卡片标题、表头 |
| `--edge` | `#0A090E` | 最外层像素黑框 |
| `--divider` | `#14151D` | 细分隔线、凹槽顶部暗线 |
| `--edge-light` / `--border` | `#4C4F5D` | 描边按钮、内沿和弱边框 |
| `--ink` | `#ECEEF5` | 主文字 |
| `--ink-muted` | `#B0B4C6` | 次要文字 |
| `--ink-faint` | `#979BAC` | 占位与辅助说明 |
| `--ink-disabled` | `#75798C` | 禁用文字 |
| `--focus` / `--indicator` / `--link` | `#6EA9EE` | 焦点、选中指示、链接 |

四级表面必须同时成立：画布 `#2D2F3C`、凹槽 `#242631`、凸起 `#42434B`、选中 `#383B4D`。
不要把所有面板压成同一个深色，也不要用纯白页面或浅色卡片。

### 4.2 主操作与状态

| 角色 | 面色 | 悬停 | 按下 | 暗压边 | 顶高光 |
| --- | --- | --- | --- | --- | --- |
| Primary | `#3368A6` | `#3C76BA` | `#285385` | `#1E4069` | `#5D8AC1` |
| Secondary | `#42434B` | `#4E505B` | `#353743` | `#1D2029` | `#5A5C66` |
| Danger | `#B84248` | `#C95056` | `#943036` | `#611E22` | `#C56469` |
| Warning | `#B47E14` | `#C48C1C` | `#94660F` | `#634308` | `#CFA146` |

信息、成功、警告、危险分别使用：

```text
--info:    #2E6BB8   --info-container:    #2D3C57
--success: #2D7D46   --success-container: #2D403E
--warning: #B47E14   --warning-container: #3C3422
--danger:  #B84248   --danger-container:  #3F2329
```

彩色实心按钮和徽章使用白字；深色面上的语义正文使用 `--on-*-container`，
不要直接拿 `--danger` / `--info` 填充色当普通正文色。

Outlined / Ghost 的选中态使用 `--primary-container: #23334A` 和
`--on-primary-container: #9CC7FA`，与实心 Primary 按钮区分。

### 4.3 禁用、槽位和滚动条

```text
--disabled-background: #363843
--disabled-border:     #4C4F5D
--disabled-shadow:     #2A2C35
--disabled-foreground: #75798C

--slot:       #20222D   --slot-grid: #323544
--slot-edge:  #14161F   --slot-rim:  #4F5262
--slot-active:#232D40

--scrollbar-track: #1C1E28
--scrollbar-thumb: #4D5061
```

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

### 5.2 字体

```css
--font-body: Compixel, "Microsoft YaHei", "Noto Sans SC", "PingFang SC", sans-serif;
--font-display: Compixel, "Microsoft YaHei", "Noto Sans SC", "PingFang SC", sans-serif;
--font-mono: Compixel, "Cascadia Mono", Consolas, "Microsoft YaHei", monospace;
```

- 正文默认 18px，小字 14px，标题 22–34px；窄屏正文可降为 16px。
- 标题使用正常字重，不用现代网页式超粗标题、大字距或全大写 eyebrow。
- 主操作、警告和危险按钮允许 2px 同色暗部硬文字阴影；普通按钮不加。
- 字体来自上游 Compixel.ttf，修改或再分发时必须保留 `licenses/` 中的 OFL 声明。

### 5.3 动效

- 普通颜色过渡约 90ms，不添加弹簧、回弹、缩放入场或漂浮动画。
- spinner 使用 `steps(4, end)` 的方块旋转；扫光只移动实色块，不做模糊光带。
- 主机设置 `data-motion="reduced"` 时必须关闭动画和过渡。
- 游戏反馈依赖位置、形状和实色变化，而不是网页式柔和淡入。

---

## 6. 组件速查

最小标记遵循 `theme-spec.md`。扩展页面时优先复用下列结构：

| 组件 | Compixel dark 的样式与行为 |
| --- | --- |
| `.button` | 默认 Primary 蓝色键帽；hover 变亮，active 使用 pressed 色并下沉 |
| `.button-secondary` / `.button-normal` | 中性灰键帽，无文字阴影 |
| `.button-tertiary` / `.button-ghost` | 描边或纯文字；选中为深蓝光容器和浅蓝文字 |
| `.button-danger` / `.button-warning` | 使用各自完整的面、亮边、压边和状态色 |
| `.icon-button` | 36px 中性键帽，保持正方形 |
| `.card` / `.panel` / `.modal` | 黑色外壳、半透明白内沿、4px 底部暗压边 |
| `.form-input` / `.form-textarea` | 32px 凹槽；focus 蓝环，invalid 红环，不加凸起 ledge |
| `.dropdown-label` | 40px 中性键帽；展开时箭头旋转，菜单限高 240px 并滚动 |
| `.checkbox` | 22px 方块，蓝底白勾；mixed 状态是白色横杠 |
| `.radio` | 旋转 45° 的像素菱形，选中为蓝色菱形和白色方心，禁止圆形 |
| `.switch` | 56×30px，几何 I/O 轨道和 30px 键帽拇指；开启右移 26px |
| `.slider` | 12px 轨道、蓝色填充和 28px 方形键帽；`--value` 同时驱动填充与位置 |
| `.progress` | 12px 凹槽，实色语义填充和 2px 顶部亮线 |
| `.table` | 真实 table；`#2B2E3A` 表头、`#242631/#2C2E38` 斑马行 |
| `.tab.active` | 灰色激活面、三边细框、4px 蓝色底条；垂直 tabs 改为左条 |
| 列表 / 菜单 / 树 / 导航 | 激活为 `--surface-hover` 和 3px 左蓝条，不用胶囊背景 |
| `.badge` / `.tag` | 直角实色语义块；outlined tag 使用透明底和语义描边 |
| `.alert` / `.banner` / `.toast` | 深色语义 container、同色边框和 4px 内嵌左强调条 |
| `.tooltip-content` | 160–240px 可读宽度，短触发器不能把气泡压窄 |
| `.slot` | 32px 深井、内外两层像素边；hover/active 使用亮蓝闭合环 |
| `.spinner` / `.skeleton` | 方块步进旋转或实色扫描，无圆形发光加载器 |
| `.code-block` | `#14161F` 深底、Compixel 等宽字形、2px 黑边 |
| 稀有度 | common 米白、uncommon 浅绿、rare 亮蓝、epic 浅红 |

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

## 7. 定制与派生

### 7.1 只换色

修改根作用域 token，不在每个组件里写一套新颜色。Primary 改色时必须同步调整：

```text
--primary
--primary-hover
--primary-pressed
--primary-edge
--primary-highlight
--primary-container
--on-primary-container
```

同时检查 `--green*` 契约别名、进度、开关、复选、滑杆和选中指示，避免只改按钮。

### 7.2 新凸起控件

沿用现有键帽变量，不复制一套随意阴影：

```css
.t17-compixel-dark-theme .machine-action {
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

### 7.3 新凹槽

```css
.t17-compixel-dark-theme .machine-well {
  padding: 8px 12px;
  color: var(--ink);
  background-color: var(--field);
  box-shadow: inset 0 2px 0 var(--divider), inset 0 -2px 0 #525461;
}
```

需要选中或聚焦时添加闭合 `outline`，不要把它做成凸起卡片。

### 7.4 新语义容器

同时定义面色、容器色和容器上的文字色。不要只给背景加透明度：

```css
.t17-compixel-dark-theme .machine-notice {
  color: var(--on-info-container);
  border: 2px solid var(--info);
  background-color: var(--info-container);
  box-shadow: inset 4px 0 0 var(--info);
}
```

---

## 8. AUI 引擎注意事项

| 问题 | 本主题的做法 |
| --- | --- |
| 根块铺背景会污染 HUD | 页面自己写 `background-color: var(--canvas)` |
| 选择器泄漏到其他主题 | 每条规则都以 `.t17-compixel-dark-theme` 开头，包括 `@media` 内 |
| 实色边被误写成渐变 | `linear-gradient` 只画同色矩形条带，不使用多色过渡 |
| 按钮 active 改 padding 导致跳动 | 上下 padding 只重新分配，总和不变；禁用态恢复原始分配 |
| 禁用被 hover 击穿 | 对宿主和伪元素分别覆盖 disabled + hover/active |
| 箭头、勾被禁用背景填成色块 | 标记保持透明背景，只改 `border-color` 或必要的几何填充 |
| tooltip 被短按钮压窄 | `min-width: 160px; max-width: 240px`，窄屏适当收窄 |
| 表格被 Flex/Grid 模拟 | 使用真实 table、共享列和 `.table-wrap` 横向滚动 |
| 原生控件与像素皮肤不一致 | 原生 `.choice` 提供尺寸和 `accent-color`；完整像素外观使用 `.checkbox` / `.radio` / `.dropdown` |
| `prefers-reduced-motion` 引擎支持有限 | 同时提供 `[data-motion="reduced"]` 兜底 |
| 图片缩放模糊 | 若页面新增像素图，在承载元素上设置 `image-rendering: pixelated` |

---

## 9. 生成后自检清单

### 风格

- [ ] 一眼能识别为 CompixelUI dark，而不是通用深色后台或绿色 Ore 默认主题。
- [ ] 画布、凹槽、凸起、选中四级表面同时存在。
- [ ] 永久 UI 全部直角；只有指定临时浮层允许 4px 圆角。
- [ ] 没有模糊阴影、外发光、玻璃拟态、装饰性渐变和截图裁片。
- [ ] 键帽有黑框、实色内沿和底部 ledge；输入保持凹槽。
- [ ] 全文使用 Compixel 字体，标题没有现代网页式超粗字重和大字距。

### 交互

- [ ] Primary、Secondary、Danger、Warning 的 hover/pressed/edge/highlight 完整。
- [ ] 按钮按下保持 40px 外盒高度，不推动周围布局。
- [ ] 开关、复选、单选、滑杆、tabs、列表和槽位都有清晰选中态。
- [ ] dropdown、tooltip、drawer、toast、accordion、tree 的展开状态和内部标记正确。
- [ ] 禁用宿主及伪元素在 hover/active 前后保持一致。
- [ ] 所有可交互元素可聚焦；键帽白环、平面蓝环均使用 `outline`。
- [ ] reduced-motion 下没有必需动画。

### 布局与可读性

- [ ] 320 / 390 / 1440px 视口无横向页面溢出，表格和槽位组自身可滚动。
- [ ] 深色面上的语义正文使用 `--on-*-container`，不是低对比度填充色。
- [ ] 颜色不是唯一状态提示，仍有勾、箭头、位置、边框或文字反馈。
- [ ] 新选择器全部限定在 `.t17-compixel-dark-theme` 下。
- [ ] 修改字体或引入上游资源时，许可证仍随主题一起分发。

---

## 10. 参考与许可

- 上游仓库：`https://github.com/Frostbite-time/CompixelUI`
- 固定版本：`923b0e682939663f75b6c4cc87184ae16913f641`
- 颜色：`module/ui-ore/src/main/kotlin/dev/compixel/ui/ore/theme/OreColors.kt`
- 绘制原语：`module/ui-ore/src/main/kotlin/dev/compixel/ui/ore/internal/OreFrame.kt`
- 尺寸：`module/ui-ore/src/main/kotlin/dev/compixel/ui/ore/theme/OreMetrics.kt`
- 字体：`module/ui-ore/src/main/xzResources/dev/compixel/ui/ore/Compixel.ttf`

本主题未打包上游 SVG、PNG 或截图裁片。随附的 Compixel 字体使用 SIL OFL 1.1；
上游项目 MIT 与字体完整许可证保存在 `licenses/`，派生和再分发时不得移除。
