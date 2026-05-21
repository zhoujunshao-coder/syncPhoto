# syncPhoto

一个简洁高效的 Android 照片自动备份工具，支持通过 SMB 协议将手机照片同步至私有云存储（如 NAS、Windows 共享文件夹）。

## 主要功能

*   **SMB 同步**：支持标准 SMB 协议，轻松连接各类 NAS (Synology, QNAP, TrueNAS) 或 Windows 共享。
*   **增量备份**：采用 MD5 校验机制，仅同步新产生的照片，避免重复传输。
*   **全量扫描模式**：支持远程与本地文件的深度比对，确保数据一致性。
*   **自动同步**：集成 WorkManager，支持在连接 Wi-Fi 时静默后台同步。
*   **设备标识**：支持多设备同步至同一共享目录，通过设备名称自动区分文件夹。
*   **安全性**：支持用户名密码认证。

## 技术栈

*   **UI**：Jetpack Compose (Material 3)
*   **异步处理**：Kotlin Coroutines & Flow
*   **本地数据库**：Room (记录已同步文件的 MD5)
*   **配置存储**：Jetpack DataStore (Preferences)
*   **后台任务**：WorkManager
*   **SMB 通讯**：[smbj](https://github.com/hierynomus/smbj)
*   **日志**：SLF4J

## 快速开始

1.  **配置服务**：在应用中输入 NAS 的 IP 地址、共享文件夹名称及登录凭据。
2.  **设置路径**：可选设置远程保存路径，默认会按设备名归类。
3.  **开始同步**：点击“保存配置并连接”，应用将启动首次扫描并执行同步。

## 权限要求

*   `INTERNET`: 用于连接 SMB 服务器。
*   `READ_EXTERNAL_STORAGE` / `READ_MEDIA_IMAGES`: 用于读取本地相册。
*   `ACCESS_NETWORK_STATE`: 用于判断 Wi-Fi 连接状态以触发自动同步。

## 开源协议

MIT License
