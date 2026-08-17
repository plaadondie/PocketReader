# 阅词阅读器（PocketReader）

一款面向英语学习者的安卓 EPUB 阅读器：

- **导入并阅读 EPUB**（自有解析器，无第三方 EPUB 依赖，自动注入阅读样式；**导入时自动识别书名**——优先 EPUB 元数据标题、其次文件名——并可**编辑书名**后确认导入）
- **导入英汉词典**：支持 **TSV 文本格式**与 **StarDict 格式**（.ifo/.idx/.dict[.dz]）
- **单击单词** → 本地词典即时释义（未命中可自动在线翻译兜底）
- **快速双击单词** → 自动选取**整个句子** → **免费在线翻译**（Google / MyMemory / 自定义接口）
- 配套能力：阅读界面面板（**背景预设**：白天/黑夜/护眼/自定义 + 自定义文字色，配色参考微信读书）、字体大小、页边距调整，设置持久化下次阅读沿用；章节目录、阅读进度记忆、书架封面

---

## 技术架构

| 层 | 选型 |
| --- | --- |
| UI | Kotlin + Jetpack Compose（Material3） |
| 渲染 | WebView：EPUB 章节 HTML + 注入 reader.css/reader.js 取词取句 |
| 存储 | Room（书籍、词典元信息、词典词条）、SharedPreferences（进度/设置） |
| EPUB | 自研解析：Zip 解压 → container.xml → OPF（manifest/spine/ncx）→ 注入资源（**导入时剥离书籍自带样式**：`<link>` 样式表 / `<style>` 块 / 内联与老式背景声明，换肤永不残留白边） |
| 词典 | 自研 TSV 导入；自研 StarDict 解析（大端索引、zlib 解压 .dz） |
| 翻译 | OkHttp + 协程：Google gtx 免费端点 / MyMemory / 用户自定义 URL 模板 |

```
app/src/main/java/com/pocketreader/app/
├── App.kt / MainActivity.kt          入口
├── data/
│   ├── epub 解析、书籍/词典仓库
│   ├── db/  Room 实体与 DAO
│   └── StarDictParser.kt
├── net/TranslationService.kt         免费翻译服务
├── settings/SettingsRepo.kt          设置存储
└── ui/                               书架 / 阅读器 / 词典管理 / 设置
```

### 交互实现要点（单击查词 / 双击译句 / 捏合退沉浸）

1. `ReaderWebView` 在 `ACTION_UP` 时判定快速单击；380ms 内同位置再次单击判定为**双击**。
2. 单击 → 延迟 330ms 触发 `onWordTap(x, y)`；双击 → 取消挂起的单击，触发 `onSentenceTap(x, y)`。
3. **双指向内捏合**（间距缩短 ≥15%）→ 触发 `onPinchIn`，用于退出全屏沉浸；捏合判定会取消挂起的单击，避免误触查词。
4. 原生把**视图像素坐标**交给注入脚本 `window.__reader.getWordInfo(x, y)`：
   - `document.caretRangeFromPoint` 定位光标 → 取词边界得**单词**；
   - 从单词向两侧按句末标点/换行扩展得**整句**。
5. 单击：本地词典查词（小写/首字母大写/词形还原 多轮尝试）；
   双击：整句送免费翻译服务，结果以底部卡片弹层展示。

### 界面设置面板（v1.2.0）

- 底部控制栏：**上一章 / 下一章 / 目录 / 界面**（界面 = 阅读设置面板）。
- 面板项：**字体大小**（A-/A+）、**页边距**（−/＋，左右 padding 6–48px）、**文字颜色**、**背景预设**。
- 背景预设四种：**☀ 白天**（白底 #FFFFFF · 深灰黑字 #2B2B2B）、**🌙 黑夜**（近黑底 #101014 · 柔和浅灰字 #9A9A9A）、**🌿 护眼**（豆绿底 #C7EDCC · 深灰字 #3F3F3F）、**🎨 自定义**（自选背景色 + 文字色，各 8 个常用色卡）。
- 所有设置（预设、自定义色、字号、边距）写入 SharedPreferences，**下次阅读自动沿用**。
- 换肤通过 CSS 变量 `--bg/--fg/--mx` 即时生效；老书在加载时自动重注入最新 reader.js/css，无需重新导入。
- v1.2.1 修复：横向清零规则**不作用于 body**（否则会覆盖页边距 padding 导致边距/字号看似不生效）；`pr-base` 强制覆写旧书残留的旧样式表，`applyReaderCss` 每次自愈重注入新脚本。

---

## 构建方法

### 方式一：Android Studio（推荐）

1. 安装 **Android Studio**（含 JDK 17+）与 **Android SDK Platform 35**。
2. File → Open 选择本项目根目录，等待 Gradle Sync 完成。
3. Run ▶ 到模拟器/真机。

### 方式二：命令行（本项目已包含 Gradle Wrapper）

```bash
# 需要 JDK 17 与 Android SDK（platforms;android-35, build-tools;35.0.0）
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

> 版本基线：AGP 8.7.3 · Kotlin 2.0.21 · Gradle 8.10.2 · compileSdk 35 · minSdk 26

---

## 词典导入

### TSV 文本词典（.txt / .tsv）

UTF-8 编码，每行一条：`单词<Tab>释义`，`#` 开头为注释，示例：

```
apple	苹果；苹果树
book	n. 书；v. 预订
run	v. 跑；运营；n. 奔跑
```

### StarDict 词典

把整个词典目录拷入手机（或放在可访问位置），App 内选择“StarDict 词典（选择目录）”并**选择该目录**。
要求目录内包含：

- `xxx.ifo`（元信息）
- `xxx.idx`（索引）
- `xxx.dict` 或 `xxx.dict.dz`（释义数据，dz 为 zlib 压缩）

> 常用英汉词库（如 简明英汉词典、牛津英汉双解 等）多为 StarDict 格式，字段支持
> `sametypesequence` 文本类（m/h/g/x/y…），音标（t/y/k）会以 `/音标/` 形式展示，
> 图片/音频字段自动跳过。大词库（十万级）导入需数分钟，进度实时显示。

---

## 免费翻译服务说明

| 引擎 | 说明 | 限制 |
| --- | --- | --- |
| Google 免费接口 | `translate.googleapis.com/translate_a/single?client=gtx`，无需 Key | 非官方端点，可能被限频/调整 |
| MyMemory | `api.mymemory.translated.net` 免费额度接口 | 单次请求长度与每日额度受限 |
| 自定义接口 | 用户自填 URL 模板 | 无 |

**自定义接口模板示例**（在“设置”中填写，支持 `{text}` `{to}` `{from}` 占位符）：

```
https://translate.example.com/api?q={text}&to={to}&from={from}
```

响应兼容三种形态：纯文本、`{"translatedText": "..."}`（或 data.translations[0]）、`["译文", ...]`。
自建 LibreTranslate 等服务的稳定性最佳。

> 免责声明：Google/MyMemory 端点属无偿公开接口而非官方 API，仅供个人学习使用；
> 请遵守目标服务条款，勿滥用。

---

## 常见问题

- **首次构建很慢**：需下载 Gradle 发行版与依赖，耐心等待即可。
- **EPUB 图片不显示**：请确认书籍解压目录完整；本应用以章节文件所在目录为基准解析相对路径。
- **点词无反应**：请先确认已导入词典（或开启“词典未命中时在线翻译单词”），并保证网络可用。
- **双击被识别成两次单击**：两次点击间隔需 < 380ms 且位移 < 70px；稍快一些再试。