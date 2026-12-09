# PhoneMote

将 Android 手机变成电脑的触摸板、飞鼠和键盘。PhoneMote 目前包含两条独立产品线：

- **蓝牙 HID 版**：手机直接模拟标准蓝牙鼠标和键盘，电脑无需安装接收器。
- **网络接收器 / Web 版**：手机浏览器通过 HTTPS/WSS 连接 Windows 接收器，支持文字透传和可选的游戏兼容输入通道。

> 当前版本：**Android 1.6（versionCode 7）**。项目可以构建、测试和实际使用，但仍在完善中。**尚未集成自动更新、持续集成、应用市场发布和完整的真机兼容矩阵。**

## 目录

- [1. 功能与适用场景](#1-功能与适用场景)
- [2. 快速使用：蓝牙 HID 版](#2-快速使用蓝牙-hid-版)
- [3. 快速使用：网络接收器 / Web 版](#3-快速使用网络接收器--web-版)
- [4. 手势与界面操作](#4-手势与界面操作)
- [5. 项目结构与实现原理](#5-项目结构与实现原理)
- [6. 开发环境](#6-开发环境)
- [7. 构建、签名与安装 APK](#7-构建签名与安装-apk)
- [8. 测试与真机验收](#8-测试与真机验收)
- [9. 双人协作与版本发布](#9-双人协作与版本发布)
- [10. 安全、隐私与第三方组件](#10-安全隐私与第三方组件)
- [11. 已知限制与后续路线](#11-已知限制与后续路线)
- [12. 常见问题](#12-常见问题)
- [许可证](#许可证)

## 1. 功能与适用场景

### 1.1 两条产品线如何选择

| 对比项 | 蓝牙 HID 版 | 网络接收器 / Web 版 |
| --- | --- | --- |
| 手机端 | Android APP，最低 Android 9（API 28） | 支持现代 WebSocket 和传感器 API 的手机浏览器 |
| 电脑端 | 支持标准蓝牙 HID 主机；当前主要针对 Windows 10/11 | Windows 10/11，运行 Python 接收器 |
| 电脑是否安装软件 | 不需要 | 需要 Python、依赖包和接收器 |
| 连接方式 | 系统蓝牙配对 | 同一局域网，HTTPS 8768 / WSS 8767 |
| 鼠标、滚轮、热键 | 支持 | 支持 |
| 飞鼠 | 支持；进入模式后自动采用当前姿态，无需校准 | 支持；当前仍使用手动校准流程 |
| 中文输入 | 通过电脑中文输入法完成拼音组词和候选选择 | 可在手机输入框输入中文，整段发送到电脑 |
| 后台连接 | 前台服务持有 HID，支持自动回连 | 受手机浏览器后台策略影响 |
| 游戏兼容输入 | 作为标准 HID 设备输入，不加载 Interception | 可选 Interception；未安装时回退普通 Windows 注入 |
| 主要优势 | 部署简单、电脑零安装、输入链路短 | 中文透传方便，便于扩展电脑端能力 |
| 主要约束 | 依赖手机 ROM 是否开放 `BluetoothHidDevice` | 当前没有访问认证，只能放在可信局域网 |

两条产品线共享部分交互概念，但实现和发布物独立。修改其中一条产品线时，不要假设另一条会自动获得相同功能。

### 1.2 蓝牙 HID 版当前能力

- 单指触摸板、左/右/中键、拖动、垂直与水平滚动、捏合缩放。
- 三指窗口切换、任务视图、显示桌面。
- 基于旋转矢量传感器的飞鼠；切换进入即可使用。
- “暂停移动”悬浮键：按住时完全冻结光标，松开后从当前姿态继续，不补偿旧位移。
- 四种触摸方向、五套即时切换主题。
- 自定义组合键、悬浮热键、按钮位置和尺寸调整。
- APP 内实时键盘：字母、数字、符号、Shift、退格、空格和回车逐键发送。
- 前台服务保持连接；界面进入后台或被销毁不主动断开 HID。
- 断线后清理旧按键状态，并尝试回连上次电脑。
- 配对记录、布局、热键、主题和参数保存在本机，不提供云同步。

## 2. 快速使用：蓝牙 HID 版

### 2.1 安装与首次配对

1. 获取由维护者签名构建的 `PhoneMote.apk`，或按照[构建章节](#7-构建签名与安装-apk)自行构建。
2. 在 Android 9 或更高版本的手机上安装并打开 PhoneMote。
3. 允许“附近设备”蓝牙权限；通知权限用于显示前台服务状态，建议一并允许。
4. 打开手机蓝牙，点顶部 **“配对”**，允许手机被其他设备发现。可发现时间约为 5 分钟。
5. 在 Windows 中打开“设置 → 蓝牙和设备 → 添加设备 → 蓝牙”，选择 PhoneMote 对应的设备条目。
6. 顶部状态显示“BT:已连接”后即可控制。电脑会将手机识别为标准鼠标和键盘，不需要运行接收器。

首次成功连接后，APP 会记住该电脑。之后打开 APP 会尝试自动回连，也可以点顶部 **“连接”**。需要换电脑时，在“面板 → 参数调整”中选择 **“配对新电脑 / 换电脑”**，再在新电脑上添加设备。

> 如果电脑或手机曾删除配对记录，两边都可能需要重新删除旧条目并再次配对。通知栏中的“断开并退出”会主动停止前台服务和 HID 连接。

### 2.2 飞鼠与暂停移动

1. 点“面板”，通过模式按钮切换到 **“飞鼠(姿态)”**。
2. 首次有效姿态会自动成为本次控制的起始方向，**不需要点校准按钮**。
3. 左右转动手机控制水平位移，前后俯仰控制垂直位移。
4. 需要调整握持姿势时，按住 **“暂停移动”**；光标会保持静止。
5. 松开后从当前姿态继续，不会跳回旧目标。
6. 如果想彻底改变起始方向，退出飞鼠再重新进入即可。

点击和拖动使用悬浮左/右/中键；飞鼠工作区的单指点击不发送鼠标点击，双指上下滑动仍可控制滚轮。

### 2.3 键盘与中文输入

蓝牙 HID 键盘发送的是**物理键码**，不是任意 Unicode 文本。

- 英文、数字和符号会直接发送；符号按美式键盘布局映射。
- 中文输入时，先把电脑切到中文输入法，再在 PhoneMote 实时键盘中输入拼音字母。
- 拼音组词和候选列表由电脑输入法处理，在电脑上选择候选。
- 实时键盘不会把手机系统 IME 的文字批量传给电脑，也不会为了弹键盘而重排悬浮按钮。

如果目标工作流需要把整段中文文字透传到电脑，请使用网络接收器 / Web 版。

## 3. 快速使用：网络接收器 / Web 版

### 3.1 安全前提

**接收器当前没有账号、口令或设备认证。任何能够访问 8767 端口的客户端都可能向电脑注入鼠标和键盘输入。**

- 只在你信任的家庭或办公局域网运行。
- 不要把 8767、8768 映射到公网，不要用于不受信的公共 Wi-Fi。
- Windows 防火墙提示时，只允许需要的专用网络，不要为了省事向所有网络开放。
- 自签名证书提供 HTTPS/WSS 安全上下文，但不等于完成访问认证。

### 3.2 安装并启动

在仓库根目录使用 Windows PowerShell：

```powershell
py -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r .\pc\requirements.txt
.\.venv\Scripts\python.exe .\pc\server.py
```

也可以在默认 Python 环境安装依赖后双击 `启动接收器.bat`。该脚本使用相对路径，不要求仓库放在某个固定盘符。

启动后终端会显示类似以下地址，实际 IP 以你的电脑为准：

```text
https://<电脑局域网IPv4>:8768/
wss://<电脑局域网IPv4>:8767
```

### 3.3 手机连接

1. 确保手机和电脑在同一可信局域网，且路由器没有开启客户端隔离。
2. 手机浏览器打开终端显示的 HTTPS 地址。
3. 首次使用自签名证书时，浏览器会提示证书不受信任。只有在可信局域网且终端显示的地址确属你的电脑时才继续；**绕过警告不等于验证接收器身份，也不提供访问认证**。遇到非预期地址或警告应停止连接。
4. 页面会自动读取当前主机名并连接 WSS；状态变为“WS:已连接”即可使用。
5. 如果未自动连接，在顶部“电脑IP”中输入接收器显示的局域网 IPv4 地址，再点“连接”。

`pc/cert.pem` 和 `pc/key.pem` 由接收器在本机生成；局域网 IP 变化时会重新生成。私钥不能提交到 Git 或发给别人。

### 3.4 网络版飞鼠与游戏兼容模式

网络版当前仍保留手动校准：

1. 切换到“飞鼠(姿态)”并允许浏览器使用姿态传感器。
2. 按页面提示平放手机，点 **“校准”** 建立水平基准，电脑光标会同时移到主屏幕中心。
3. 之后可再次校准，以当前姿势作为中心。

全屏游戏无法读取普通光标移动时，可以尝试“游戏兼容模式”。接收器会优先调用本机 `pc/interception.dll`；未安装驱动或调用失败时回退到 `SetCursorPos`，部分 Raw Input / DirectInput 游戏可能仍无法识别。该 DLL 和驱动不由本仓库分发，授权要求见[第三方组件说明](#103-interception-与第三方依赖)。

这是尚未提供安装支持的高级可选项：项目目前不提供驱动下载、支持架构清单、安装验证或卸载教程。不要在来源和授权未核验时从第三方网站下载 DLL，也不要把它打入商业安装包。

### 3.5 网络版文字输入与停止接收器

网络版点顶部 **“键盘”**，在手机输入框中输入文字，再点 **“发送”**；输入框非空时按回车也会发送文字，空输入框按回车则发送电脑回车键。发送前先让电脑目标输入框获得焦点。该路径通过 `text` 消息让接收器调用 `keyboard.type`，**不是剪贴板同步**。

停止接收器时，在启动它的终端按 `Ctrl+C`；通过批处理启动时，切换到“PhoneMote Receiver”窗口后按 `Ctrl+C`。不要误结束其他 Python 进程。可用以下命令检查端口，若无输出表示 8767/8768 已没有监听进程：

```powershell
Get-NetTCPConnection -LocalPort 8767,8768 -State Listen -ErrorAction SilentlyContinue
```

不再使用时，还应在 Windows 防火墙中移除不再需要的入站例外。

## 4. 手势与界面操作

### 4.1 触摸板手势

| 手势 | 动作 |
| --- | --- |
| 单指滑动 | 移动鼠标 |
| 单指轻点 | 左键单击 |
| 快速双击 | 两次左键单击 |
| 第二次按下后拖动 | 左键按住并拖动 |
| 双指轻点 | 右键 |
| 双指上下滑动 | 垂直滚轮 |
| 双指左右滑动 | 水平滚动 |
| 双指捏合 / 张开 | Ctrl + 滚轮缩放 |
| 三指轻点 | 中键 |
| 三指左右滑动 | Alt + Tab |
| 三指上滑 | Win + Tab |
| 三指下滑 | Win + D |

蓝牙版额外提供四种握持方向；切换后，触摸位移和方向纹理会同步旋转。

### 4.2 热键、主题与布局

触摸板基础手势由两条产品线共享；以下完整主题、四种握持方向、实时键盘和面板互斥描述以**蓝牙版**为准。网络版保留较早的界面，支持其页面中提供的热键和布局操作，但没有与蓝牙版完全对齐的主题、实时键盘和管理文案。

- **热键**：添加名称、Ctrl/Shift/Alt/Win 修饰键和主键，例如 `Ctrl+Shift+S`。
- **设为悬浮 / 取消悬浮**：控制热键是否出现在主工作区。
- **管理热键**：进入或退出删除管理模式，避免“收 / 浮”等歧义缩写。
- **布局**：单指拖动悬浮按钮；点选按钮后用双指捏合调整大小，点“完成”保存。
- **面板互斥**：普通面板、热键和实时键盘同时只展开一个；点击空白处会收起。
- **主题**：午夜蓝、石墨黑、鼠尾草、鸢尾紫、月光白，系统状态栏同步明暗。

上述配置存于 APP 或浏览器的本地存储。卸载 APP、清除应用数据或清理浏览器站点数据会删除配置，且当前没有备份与云同步功能。

## 5. 项目结构与实现原理

### 5.1 目录结构

```text
PhoneMote/
├─ android/bluetooth-hid/        # 蓝牙 HID Android APP
│  ├─ AndroidManifest.xml
│  ├─ assets/index.html         # 本地 WebView 控制台与手势状态机
│  ├─ src/com/btmouse/          # Activity、前台服务、HID、传感器桥
│  ├─ build.py                  # 无 Gradle 构建入口
│  └─ version.properties        # VERSION_CODE / VERSION_NAME
├─ phone/index.html             # 网络版手机浏览器控制台
├─ pc/
│  ├─ server.py                 # HTTPS/WSS 与 Windows 输入注入
│  ├─ cert_gen.py               # 本机自签名证书生成
│  └─ requirements.txt
├─ tests/
│  ├─ bluetooth-ui.test.js      # 蓝牙页面交互回归
│  ├─ java/com/btmouse/         # HID 纯 Java 协议测试
│  ├─ test_server.py            # 网络接收器协议测试，使用假输入设备
│  └─ run_tests.py              # 统一测试入口
├─ 启动接收器.bat
├─ CONTRIBUTING.md
├─ LICENSE
└─ README.md
```

`.temp/`、`dist/`、APK、IDSIG、密钥、证书和本机第三方 DLL 都是本地文件，不进入版本控制。

### 5.2 蓝牙 HID 数据流

```mermaid
graph LR
  A[WebView 控制台] --> B[BT JavaScriptInterface]
  B --> C[MainActivity]
  C --> D[MouseService 前台服务]
  D --> E[HidController]
  E --> F[Android BluetoothHidDevice]
  F --> G[电脑标准蓝牙 HID 鼠标与键盘]
  H[SensorBridge] --> A
```

| 模块 | 责任 |
| --- | --- |
| `MainActivity.java` | WebView、权限、系统栏与安全区、服务绑定、JS 桥接 |
| `MouseService.java` | 前台服务生命周期、状态通知、断开并退出 |
| `HidController.java` | HID 注册、配对主机记忆、连接状态机、自动回连、报告发送 |
| `HidProtocol.java` | HID 描述符、鼠标/键盘/AC Pan 编码、键码和组合键映射 |
| `SensorBridge.java` | Android 旋转矢量采样，向页面提供姿态向量 |
| `assets/index.html` | 模式、手势、飞鼠映射、实时键盘、主题、热键与本地设置 |

包名 `com.btmouse` 是为覆盖安装兼容而保留的内部标识；对外产品名是 PhoneMote。

### 5.3 HID 报告约定

| Report ID | 用途 | 编码概要 |
| --- | --- | --- |
| 1 | 鼠标 | 3 个按钮位，X/Y/Wheel 三个有符号相对字节，单轴每帧限制在 -127～127 |
| 2 | 键盘 | 8 字节启动键盘报告：修饰键、保留字节、最多 6 键 rollover |
| 3 | Consumer AC Pan | 16 位有符号小端水平滚动量 |

超长鼠标位移会拆成多个报告。实时键盘仅接受可映射的美式键盘 ASCII 键码；不支持的 Unicode 字符会被拒绝，避免只发送半段文字。

### 5.4 网络版数据流与消息

```mermaid
graph LR
  A[手机浏览器 phone/index.html] -->|HTTPS/WSS| B[pc/server.py]
  B --> C[pynput 鼠标与键盘]
  B --> D[SetCursorPos 回退通道]
  B --> E[可选 Interception 驱动]
  C --> F[Windows]
  D --> F
  E --> F
```

手机发送 JSON 消息，主要字段包括：

| 字段 | 含义 |
| --- | --- |
| `dx`, `dy` | 相对位移；带 `abs: 1` 时进入游戏兼容通道 |
| `click` | `left` / `right` / `middle` 原子点击 |
| `btn` | 左/右键按住；`null` 释放由本服务实际按住的键 |
| `scroll`, `hscroll`, `zoom` | 垂直滚轮、水平滚轮、Ctrl + 滚轮 |
| `key` | 回车、退格、Tab、Esc |
| `combo` | 例如 `ctrl+c`、`ctrl+shift+s`、`win+d` |
| `hotkey` | `alt_tab`、`win_tab`、`win_d` |
| `text` | 通过电脑接收器整段输入文字，可包含中文 |
| `center` | 将光标移到主屏幕中心，用于网络版校准 |

## 6. 开发环境

### 6.1 获取源码

```powershell
git clone https://github.com/zeroonew/PhoneMote.git
Set-Location .\PhoneMote
```

### 6.2 蓝牙 APP 构建依赖

先检查基础工具：

```powershell
git --version
python --version
javac -version
node --version
```

- Git 2.x。
- Python 3.10 或更高版本（建议）；构建脚本本身只使用 Python 标准库。
- JDK 17，确保 `javac`、`jar`、`keytool` 在 `PATH`。
- Android SDK：
  - Android Platform 35；
  - Android SDK Build-Tools，建议安装 35.x，需包含 aapt2、d8、zipalign、apksigner；
  - 可选 Platform-Tools，用于 `adb install`。
- 不需要 Gradle，也不需要 Android Studio 打开项目；可通过 Android Studio 的 SDK Manager 安装上述组件并接受相应 SDK 许可。

最低运行版本为 API 28，目标版本为 API 35。Java 源码按 Java 8 兼容级别编译。

PowerShell 临时指定 SDK 的示例：

```powershell
$env:ANDROID_SDK_ROOT = "C:\path\to\Android\Sdk"
python .\android\bluetooth-hid\build.py
```

`PHONEMOTE_ANDROID_SDK` 优先级最高，其次为 `ANDROID_SDK_ROOT`、`ANDROID_HOME`。原开发机也兼容项目内 `.temp/android-sdk` 的目录布局，但该目录不会提交。

构建脚本自己定位 Build-Tools，不要求把 apksigner 加入 `PATH`。若要直接使用文中的 `adb`、`aapt2`、`apksigner` 命令，请按实际安装版本配置当前终端，例如：

```powershell
$env:Path = "$env:ANDROID_SDK_ROOT\build-tools\<已安装版本>;$env:ANDROID_SDK_ROOT\platform-tools;$env:Path"
```

将 `<已安装版本>` 替换为真实目录名，不要原样执行占位符。Windows 10/11 是当前主要构建环境；脚本也保留其他桌面平台的基础工具发现逻辑，但网络接收器及完整发布测试仍要求 Windows。

### 6.3 测试和网络版依赖

- Node.js 18 或更高版本。
- Python 3.10 或更高版本（建议）。
- JDK 17，用于编译并运行 HID 协议测试。
- 网络版与网络协议测试需要 `pc/requirements.txt` 中的 `pynput`、`websockets`、`cryptography`。

建议使用项目内 `.venv`，不要为项目测试随意修改全局 Python 环境：

```powershell
py -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r .\pc\requirements.txt
.\.venv\Scripts\python.exe .\tests\run_tests.py
```

蓝牙页面和 HID 协议测试不依赖这些 Python 第三方包；网络协议测试需要它们。

## 7. 构建、签名与安装 APK

### 7.1 普通构建

在仓库根目录执行：

```powershell
python .\android\bluetooth-hid\build.py
```

成功输出：

```text
dist\PhoneMote.apk
```

脚本依次完成 aapt2 链接、Java 编译、D8、ZIP 对齐、APK 签名和签名验证。`.temp/build/bluetooth-hid/` 是可删除的中间目录，`dist/` 不提交。

> **APK 生成成功、apksigner 验证通过，只证明包被某把密钥正确签名，不代表它是可覆盖旧版的正式发布物。** 正式发布前必须额外确认签名配置和新旧证书摘要。

### 7.2 版本号

编辑 `android/bluetooth-hid/version.properties`：

```properties
VERSION_CODE=7
VERSION_NAME=1.6
```

发布新版本时：

- `VERSION_CODE` 必须单调递增，通常每次发布加 1；Android 用它判断升级顺序。
- `1.6` 是历史两位显示版本；下一版起采用三位语义化版本，例如下一次 MINOR 发布为 `1.7.0`。修复问题提升 PATCH，向后兼容的新功能提升 MINOR，不兼容变更提升 MAJOR。
- 不要只改界面文字而忘记修改该文件；发布时同步检查 README 顶部版本。
- 当前唯一独立编号的安装物是 Android APK；网络版随同一源码标签提供，暂不单独编号。

### 7.3 调试签名与正式签名

未提供签名配置时，脚本会生成本机 `android/bluetooth-hid/debug.keystore` 并用标准调试凭据签名。它适合本地开发，**不能覆盖安装由另一把密钥签名的 APK**。

为了延续现有 PhoneMote / 旧包名 APP 的覆盖安装链，维护者必须安全保管当前签名密钥，并确保发布构建使用同一把钥匙。密钥应通过密码管理器、加密介质等安全渠道交接，**不得通过 Git、群聊或公开工单传递**。

自定义签名需要以下环境变量：

- `PHONEMOTE_KEYSTORE`
- `PHONEMOTE_STORE_PASS`
- `PHONEMOTE_KEY_ALIAS`
- `PHONEMOTE_KEY_PASS`

请通过团队批准的密码管理器、秘密注入工具或受保护的发布会话提供它们。**不要把真实密码直接替换进 PowerShell 赋值命令，也不要写进脚本、README、工单或终端历史。** 构建后清理当前终端中的相关变量：

```powershell
Remove-Item Env:PHONEMOTE_STORE_PASS -ErrorAction SilentlyContinue
Remove-Item Env:PHONEMOTE_KEY_PASS -ErrorAction SilentlyContinue
Remove-Item Env:PHONEMOTE_KEYSTORE -ErrorAction SilentlyContinue
Remove-Item Env:PHONEMOTE_KEY_ALIAS -ErrorAction SilentlyContinue
```

未来若引入 CI，应使用加密 Secrets 和受保护的发布环境；目前尚未配置。

**Android 签名密钥丢失后不能靠“轮换密钥”恢复原覆盖升级链。** 必须保留加密离线备份并定期验证可恢复性；若疑似泄露，应立即停止发布并单独制定用户迁移和新签名链方案，不能按普通 Token 撤销处理。

### 7.4 安装与覆盖升级

连接手机并开启 ADB 后：

```powershell
adb install -r .\dist\PhoneMote.apk
```

如果提示签名不一致，先核对本次构建是否使用正确密钥。直接卸载旧版虽然能绕过签名冲突，但会删除本机配置并可能影响既有配对，不能作为默认升级步骤。

可用 apksigner 对比新旧 APK 的**签名证书 SHA-256 摘要**。上一版必须取自团队留存的可信正式制品，不要从来源不明的下载站取得：

```powershell
apksigner verify --print-certs .\PhoneMote-previous.apk
apksigner verify --print-certs .\dist\PhoneMote.apk
aapt2 dump badging .\dist\PhoneMote.apk
Get-FileHash -Algorithm SHA256 .\dist\PhoneMote.apk
```

aapt2 输出应确认包名 `com.btmouse`、预期的 versionCode/versionName、minSdk 28 和 targetSdk 35。`Get-FileHash` 得到的是 **APK 文件 SHA-256**，与签名证书摘要是两项不同记录，都应写入发布记录。

### 7.5 更新分发现状

**当前没有 APP 内版本检查、更新下载、自动安装或静默更新。** 新版本需要维护者手动构建、验证并发布，用户再手动安装同签名 APK。

当前已经定义了**手动 GitHub Release 规范**，但这不表示已经创建任何公开 Release 或更新源。首次 APK Release 实际建立前，使用者需要自行构建，或使用维护者以可信方式提供的签名 APK。自动更新、CI 发布和公开分发渠道仍属于后续工作。

## 8. 测试与真机验收

### 8.1 自动化测试

配置好 Node、JDK 和网络版 Python 依赖后，在根目录运行：

```powershell
python .\tests\run_tests.py
```

测试入口包含：

- 22 组蓝牙页面交互测试：连接状态、输入路由、面板互斥、飞鼠自动起始姿态、暂停移动、方向、主题、热键、实时键盘和布局状态。
- 14 组 HID 协议测试：描述符、报告编码、限幅、键码、组合键、ASCII 和 AC Pan。
- 47 组网络接收器协议测试：使用假鼠标和假键盘验证消息序列，不主动执行真实输入。
- 3 个 Python 文件的语法检查。

测试组合脚本和 class 文件写入 `.temp/tests/`。上述数量是当前回归基线，后续以实际输出为准。网络接收器测试仅在 Windows 运行；其他平台会明确跳过，而不是把跳过算作通过。**正式 APK 发布测试必须在 Windows 上执行，任何非预期跳过都视为未完成。**

也可以单独执行：

```powershell
node .\tests\bluetooth-ui.test.js
python .\tests\test_server.py
```

### 8.2 APK 发布前真机清单

自动化测试不能替代蓝牙协议栈、手机 ROM 和电脑驱动的联合验收。**以下项目是每次正式 APK 发布的最低必检集；任何必检项未完成都会阻断该 APK Release，但不妨碍仅公开源码。**

- [ ] 首次配对、主动连接、取消配对后的错误提示。
- [ ] 息屏/切后台/销毁界面后的前台服务与 HID 状态。
- [ ] 断线自动回连，以及“换电脑”不会被旧主机抢连。
- [ ] 触摸板点击、拖动、滚动、缩放、三指热键。
- [ ] 飞鼠首次进入、重新进入、暂停移动和松开后的连续性。
- [ ] 四种触摸方向、五套主题、横竖屏和挖孔/系统栏避让。
- [ ] 实时键盘、Shift、符号、退格、空格、回车和电脑中文输入法候选。
- [ ] 悬浮按钮布局在键盘展开/收起后不被改写。
- [ ] 新旧 APK 签名一致，能够覆盖安装，versionCode 已递增。
- [ ] 网络版只在隔离的可信测试局域网验收，不暴露公网。

## 9. 双人协作与版本发布

详细流程见 [CONTRIBUTING.md](CONTRIBUTING.md)。两位维护者的最小约定如下：

1. `main` 始终保持可构建、可测试；功能开发使用 `feat/*`、`fix/*` 或 `docs/*` 分支。
2. 每次变更保持聚焦，不把蓝牙版、网络版和发布配置混成一个难以审查的大提交。
3. 提交前运行测试和 `git diff --check`，并检查是否误加入 APK、密钥、证书或本机路径。
4. 通过 Pull Request 说明变更、风险、测试证据和是否需要真机验收，另一位维护者审查后合并。
5. 版本号只在发布任务中统一修改，避免两位维护者同时递增造成冲突。
6. 正式发布必须由持有正确签名密钥的一方构建，并核对证书摘要、APK 完整性和版本信息。
7. 今后若创建 GitHub Release，APK、文件 SHA-256、标签和发布说明必须对应同一精确提交和同一构建；当前这些是**拟定的手动流程**，不代表已经存在公开 Release。

建议在 GitHub 仓库设置中保护 `main`，要求 PR 审查；分支保护和 CI 需要仓库管理员实际配置，本仓库中的文档不会自动开启它们。当前是否已启用必须由管理员实际核验，不能根据本文假设。

## 10. 安全、隐私与第三方组件

### 10.1 输入控制权限

PhoneMote 的核心能力是远程输入，本身具有高权限影响：

- 只配对和连接你信任的电脑。
- 不使用时要停止网络接收器；蓝牙版可通过通知栏“断开并退出”主动结束。
- 不在锁屏、支付、密码输入等敏感场景进行不受控测试。
- 发现误触、卡键或异常连接时，先释放按键并停止服务，再排查原因。

### 10.2 本地数据与密钥

- APP 设置、热键和上次主机信息保存在本机。
- 网络版使用自签名证书；`pc/key.pem` 是私钥。
- `*.keystore`、`*.jks`、`*.p12`、`*.pfx`、`cert.pem`、`key.pem` 和第三方 DLL 均已加入 `.gitignore`。
- `.gitignore` 只是预防措施，提交前仍需人工检查；一旦密钥进入公开历史，应按泄露事件处理，而不是只补一行忽略规则。

### 10.3 Interception 与第三方依赖

网络版可选使用 Interception，但仓库不包含 `interception.dll` 或驱动安装包。需要使用的一方应从可信来源自行获取并核验驱动、库文件和授权条款。

| 组件 | 用途与版本来源 | 仓库是否分发 | 发布时注意 |
| --- | --- | --- | --- |
| Android SDK Platform / Build-Tools | 构建 APK；Platform 35，Build-Tools 以本机安装为准 | 否 | 构建工具不随源码仓库分发，遵守其上游条款 |
| pynput、websockets、cryptography | 网络接收器运行依赖；版本下界见 `pc/requirements.txt` | 否，由 pip 另行安装 | 将来若打包进安装物，需保留上游许可与声明 |
| Interception | 可选游戏兼容输入；当前未锁定版本 | 否 | 许可及再分发条件尚未由本项目核验，不提供商用或部署授权结论 |

**Apache-2.0 只适用于本项目中具备相应授权条件的自有代码，不替第三方组件授予商用、再分发或部署权。** 对外产品化、收费或打包分发前，必须单独完成 Interception 及其他依赖的许可证合规审查；审查完成前，本仓库不提供 Interception 的分发授权结论。

## 11. 已知限制与后续路线

### 11.1 当前限制

- 没有自动更新、持续集成、正式发布签名托管和应用市场合规流程。
- 真机兼容性依赖 Android ROM 的 HID 实现和电脑蓝牙驱动，尚未形成完整设备矩阵。
- 蓝牙键盘不能直接发送任意 Unicode；中文依赖电脑输入法。
- 网络版没有访问认证，且与蓝牙版的飞鼠、键盘和界面能力并未完全对齐。
- Interception 不分发，游戏兼容模式可能退回普通注入而失效。
- 本地配置没有备份、云同步或迁移工具。
- 应用图标、发布元数据、崩溃收集和诊断体验仍待完善。

### 11.2 路线建议

**P0：先保证可安全维护**

- 完成两位维护者的签名密钥安全交接和恢复预案。
- 建立主要手机 ROM + Windows 蓝牙适配器真机矩阵。
- 为网络接收器增加访问认证、绑定设备管理和更明确的防火墙配置。
- 固化可复现构建、签名核对和发布检查清单。

**P1：改善发布与持续交付**

- 设计用户主动确认的更新检查和同签名 APK 分发；校验版本、SHA-256 与签名后再安装。
- 增加 CI，自动运行 JavaScript、Java、Python 测试和 APK 构建，但不公开签名材料。
- 完善并验证人工 GitHub Releases、版本说明、文件 SHA-256 和必要的回滚方案；只有实际创建并核验后才算建立发布渠道。
- 评估应用图标、崩溃诊断和发布合规。

**P2：统一产品体验**

- 对齐网络版与蓝牙版的飞鼠无校准交互、实时键盘和主题能力。
- 改进本地配置导出/导入和迁移。
- 在不牺牲前台服务保活与 HID 稳定性的前提下扩展平台支持。

路线中的项目均为计划，不是现有功能承诺；优先级可依据真实用户反馈调整。

## 12. 常见问题

### 手机配对列表里找不到 PhoneMote

检查蓝牙和“附近设备”权限，重新点“配对”并允许可发现。部分 ROM 不开放 `BluetoothHidDevice`，这种情况无法仅靠修改电脑设置解决。

### 切后台后断开

确认前台服务通知仍在，检查系统省电策略和后台限制。若点了通知栏“断开并退出”，需要重新打开 APP 并连接。不要把清理后台或强行停止服务当作正常切换界面。

### 飞鼠方向不合适或有跳变

蓝牙版退出飞鼠再进入，让当前姿态重新成为起始方向；调整握持姿势时按住“暂停移动”。网络版按页面流程重新校准，并注意地磁干扰。

### 实时键盘输入中文没有候选

先确认电脑当前输入焦点和中文输入法正常。PhoneMote 发送拼音键码，候选由电脑输入法生成；它不会直接发送汉字 Unicode。

### 网络版显示 WS 失败

检查手机和电脑是否在同一可信局域网、Windows 防火墙、路由器客户端隔离、IP 是否变化，以及手机是否继续访问了正确的自签名 HTTPS 页面。不要把“开放公网端口”当作排障方法。

### 游戏里的光标仍不动

蓝牙版会被系统识别为标准 HID，但具体游戏仍可能限制输入设备。网络版可尝试游戏兼容模式；没有合法安装 Interception 时，回退通道不保证兼容 Raw Input / DirectInput 游戏。

### 新 APK 无法覆盖安装

优先核对新旧 APK 的签名证书和 versionCode。不同维护者各自生成的调试密钥互不兼容；不要为了省事直接发布另一把临时密钥签名的版本。

## 许可证

本项目使用 [Apache License 2.0](LICENSE)。在遵守许可文本、版权与声明保留、修改说明、专利及商标等相关条款的前提下，可用于个人、团队或商业场景。

第三方 SDK、库、驱动和工具仍遵循各自许可证；本项目的许可证选择不构成对第三方权利的扩展或替代。
