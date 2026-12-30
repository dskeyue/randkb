# RAND键盘（Android 输入法）

纯 Java、零第三方依赖的 Android 输入法：随机数字键盘 + 离线英文 QWERTY + 离线中文拼音（本地约 4.8 万词条，不联网）。

当前版本：**v1.7.24（versionCode 42）**，包名 `com.example.randkb`，minSdk 26，targetSdk 34。

## 功能

- **随机数字**：每次弹出随机排列 0-9，盘内 `↻` 可重新随机。
- **英文**：大小写、符号页、退格长按连删。
- **中文拼音**：离线候选词，支持 `nihao → 你好`、整词提交、连续拼音与前缀续选。
- 键盘窗口设置 `FLAG_SECURE`；不申请网络权限，不保存输入历史。

## 安装

- 下载 Release 中的 APK：<https://github.com/dskeyue/randkb/releases>
- 安装后在系统设置中启用并选择「RAND键盘」。

## 构建

需要 Android SDK（aapt2、d8、apksigner）。执行：

```sh
./build.sh
```

产物：`build/randkb-debug.apk`

## 目录

```
AndroidManifest.xml
build.sh
assets/dictionary/   拼音词库
res/                 布局、图标、字符串等资源
src/                 Java 源码
```

## 许可

本项目使用 GNU General Public License v3.0（GPL-3.0）许可，见 [LICENSE](LICENSE)。完整源码随仓库提供；修改后再分发需同样以 GPL-3.0 开源。拼音词库数据来自 MIT 许可的 pypinyin 与 jieba，声明见 `assets/dictionary/NOTICE.txt`（MIT 与 GPL-3.0 兼容）。

## 隐私

不申请网络权限，不保存输入历史，设置仅保存在本机。
