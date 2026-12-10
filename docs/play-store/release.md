# DeviceAtlas Google Play 发版指南

## 包名与安装

Play 包名已设为 `com.lindsaymarshallwwsw.deviceatlas`，配置在 `app/build.gradle.kts` 的 `atlasPlayApplicationId`。在 Play Console 创建应用时核对账号和包名可用性。Google Play 包名一经登记便是永久标识。[创建应用与包名规则](https://support.google.com/googleplay/android-developer/answer/9859152)

Kotlin、AIDL、R8 和 Activity 的代码命名空间仍用 `com.atlas.deviceinfo`。Play 的 Shizuku authority 为 `com.lindsaymarshallwwsw.deviceatlas.shizuku`，由打包时的 `applicationId` 生成。Shizuku 绑定使用实际包名和现有类名。旧侧载包 `com.atlas.deviceinfo` 和新 Play 包可以同时安装，各自有独立的数据、权限、应用图标入口和签名。两个入口都显示 DeviceAtlas，可按包名在 ADB 核对。设备上原有设置和 Root 或 Shizuku 应用授权需在新包内重新配置。

```powershell
$playPackage = 'com.lindsaymarshallwwsw.deviceatlas'
adb shell pm list packages --user 0 $playPackage
adb shell pm list packages --user 10 $playPackage
adb shell dumpsys package $playPackage | Select-String 'versionCode|versionName'
.\scripts\power-bench.ps1 -PackageName $playPackage -Label 'play'
```

Play 测试包通过 Play 安装链接发给测试人员，本机亦可用 App Bundle Explorer 下载 Play 签名 APK 进行验证。手动侧载仍按 OnePlus 12 的 Island 双空间约定执行 `adb install -r --user 0 "<APK 路径>"`。

## 隐私政策地址

从 [隐私政策 HTML](privacy-policy.html) 或 [Markdown 源稿](privacy-policy.md) 开始，替换 `{{DEVELOPER_NAME}}`、`{{CONTACT_EMAIL}}`、`{{EFFECTIVE_DATE}}`。开发者名称与 Play 商店身份保持一致，邮箱使用可收件的地址。

GitHub Pages 可直接托管 HTML。将填好的 `privacy-policy.html` 放在 Pages 发布分支根目录，并加入空的 `.nojekyll`。将 Pages 发布源设为该分支的根目录。部署后用无登录浏览器打开 `https://<owner>.github.io/<repo>/privacy-policy.html`，核对中英文锚点、日期和联系邮箱。把同一地址填入 Play Console「隐私政策」，并通过 `ATLAS_PLAY_PRIVACY_POLICY_URL` 注入构建，供应用设置内打开。[设置 GitHub Pages 发布源](https://docs.github.com/en/pages/getting-started-with-github-pages/configuring-a-publishing-source-for-your-github-pages-site) · [Google Play 用户数据政策](https://support.google.com/googleplay/android-developer/answer/10144311)

## 上传密钥与发版命令

Google Play 新应用默认使用 Google 生成并管理的应用签名密钥。开发者使用独立的上传密钥签 AAB。Google 验证上传证书，再用应用签名密钥签发给用户的 APK。在 Play Console 的应用签名页面分别核对两个证书的 SHA-256。首次上传前选择签名方案。旧侧载 APK 签名使用现有 `ATLAS_*`，与这两个 Play 用途分开。[Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756)

1. 在仓库外创建并备份上传密钥。下面的命令交互输入密码，证书有效期按长期维护需求设置。向 Play 提供公有证书或签好的 AAB，私钥和密码保存在自己的密钥库中。

   ```powershell
   $uploadKey = '<仓库外的绝对路径>/deviceatlas-upload.p12'
   & "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -keystore $uploadKey -storetype PKCS12 -alias deviceatlas-upload -keyalg RSA -keysize 2048 -validity 10000
   & "$env:JAVA_HOME/bin/keytool.exe" -list -v -keystore $uploadKey -alias deviceatlas-upload
   & "$env:JAVA_HOME/bin/keytool.exe" -exportcert -rfc -keystore $uploadKey -alias deviceatlas-upload -file '<仓库外的绝对路径>/deviceatlas-upload-cert.pem'
   ```

2. 通过本机 `~/.gradle/gradle.properties` 或进程环境变量注入 `ATLAS_PLAY_STORE_FILE`、`ATLAS_PLAY_STORE_PASSWORD`、`ATLAS_PLAY_KEY_ALIAS`、`ATLAS_PLAY_KEY_PASSWORD` 和 `ATLAS_PLAY_PRIVACY_POLICY_URL`。PKCS12 密钥密码通常与库密码相同。Windows 的 Gradle properties 路径可用正斜杠。将 SHA-256 从上传用公有证书抄到参数。Play 注册上传证书后，用 Console 的上传证书复核该值。
3. 使用 JDK 17、Android SDK 36、支持 `zipalign -P 16` 的 SDK Build Tools 35.0.0 或更新版本，以及官方 bundletool 独立 JAR。在项目根目录执行以下命令，默认包含单元测试。[bundletool 发布页](https://github.com/google/bundletool/releases) · [Android 16 KB 页大小](https://developer.android.com/guide/practices/page-sizes)

   ```powershell
   .\scripts\release.ps1 -Format AAB `
     -BundletoolPath '<本机 bundletool JAR 路径>' `
     -ExpectedUploadCertSha256 '<上传证书 SHA-256>'
   ```

   签名构建入口为 `./gradlew.bat :app:testReleaseUnitTest :app:bundleRelease -PatlasDistribution=play`。发版脚本还验证 JAR 签名和上传证书、包和清单结构、嵌入 R8 映射、arm64 ELF LOAD 段以及从 AAB 生成的 APK 分包对齐。通过后在 `dist/play/DeviceAtlas-v<versionName>-<versionCode>-play/` 一次归档 `.aab`、`.aab.sha256` 和 `mapping.txt`。AAB 已嵌入映射，Play 自动读取。保留归档用于同版本堆栈还原，若 Console 缺失可在 App bundle explorer 核对对应版本的去混淆文件。后续每次上传提高 `atlasVersionCode`，已归档的 AAB 不覆盖。[Play 去混淆文件](https://support.google.com/googleplay/android-developer/answer/9848633)
4. 需要本机预演时，用独立测试密钥设置 `ATLAS_PREVIEW_STORE_FILE`、`ATLAS_PREVIEW_STORE_PASSWORD`、`ATLAS_PREVIEW_KEY_ALIAS`、`ATLAS_PREVIEW_KEY_PASSWORD`，在上述脚本命令加 `-PlayPreview`，并传测试证书指纹。输出使用 `com.example.deviceatlas.preview`、无效域名的隐私链接和 `dist/play-preview/`。这个包只用于验证构建和分包。
5. 签名侧载包可用 `./scripts/release.ps1 -ExpectedApkCertSha256 '<侧载签名证书 SHA-256>'`。默认发布目录里的 v2.1.0 与 v2.2.0 APK 及其校验文件受保护。回归构建可指定空的 `-DistDir`，后续侧载发版按已有流程提升版本。

## 个人账号封闭测试

1. 确认个人开发者身份、联系邮箱等账号验证。若主页要求设备验证，账号所有者使用 Play Console 移动应用在符合条件的真实 Android 设备上完成。[开发者设备验证](https://support.google.com/googleplay/android-developer/answer/14316361)
2. 创建应用，填写已确认包名、默认语言、联络方式、上架素材、App access、广告声明、目标受众、内容分级、隐私政策和[数据安全](data-safety.md)。标准模式无需登录或特殊访问。可向审核员说明基础诊断可直接打开，定位和网络检测可按需体验，并如实说明高级读取是可选项。
3. 先用内部测试检查 Play 签名安装、隐私链接、权限和兼容性。完成应用配置后建立封闭轨道，加入真实测试者，发给他们 opt-in 链接和测试清单。对适用规则的个人账号（2023 年 11 月 13 日之后创建），申请正式版权限时至少 12 名测试者须已连续加入封闭测试 14 天。退出后重加入需重新累计连续时长。后台以 Console 显示的资格为准。[个人账号测试要求](https://support.google.com/googleplay/android-developer/answer/14151465)
4. 收集测试者实际操作和反馈。记录加入日期、版本、Android 版本、机型、场景、问题和处理结果。可请测试者覆盖无 Root/无 Shizuku、定位拒绝和仅大致定位、网络检测取消及确认、离线状态、报告脱敏、隐私链接和 Play 更新安装。

| 正式版申请问卷 | 填写依据 |
| --- | --- |
| 如何找到测试者、参与程度怎样 | 填实际招募渠道、覆盖机型、执行的场景和参与情况。说明测试者尝试哪些功能，如何使用，避免虚填人数和行为。 |
| 收到哪些反馈、如何收集 | 填实际反馈渠道、可复核的问题和典型意见。摘要应说明设备或权限差异。 |
| 目标用户和应用价值 | Android 手机用户和有设备诊断需求的人群。说明标准模式提供硬件、电池、温度和网络诊断。预计安装量按实际预估填写。 |
| 封测后做了哪些调整、何以达到发布条件 | 列出根据反馈完成的修改、复测证据和剩余限制，关联版本号。提交后等正式版权限审核，权限获批再提正式版本身。 |

## 上传前对照

| 检查 | 预期 |
| --- | --- |
| API 和设备兼容性 | 清单 targetSdk 36、minSdk 29。当前含 arm64-v8a 原生依赖，AAB 脚本校验 ELF 16 KB 和生成的 APK 分包 16 KB 对齐。用 16 KB 环境和一台普通 ARM64 设备做实际安装冒烟。 |
| 无 Root / 无 Shizuku | 首次启动默认标准模式，硬件、存储、电池、温度和报告可独立使用。设备未提供的指标显示缺失。已有授权渠道的高级显示需要用户主动切换。 |
| 常规权限与隐私 | 定位在网络与定位页由用户触发。拒绝或只给大致位置仍可使用其他功能。Play 版移除了电话状态权限、后台定位和设备坐标在线反查路径。 |
| 联网检测 | 打开窗口或进入网络页不应自动做公网 IP 查询。点击检测应先显示目的和去向。取消后保留本地功能，确认后才连接外部端点。 |
| 特权读取 | Play 版移除了跨应用 AppOps、进程列表和模块环境诊断。高级模式仍使用设备已有授权读取部分硬件指标。审核说明应如实披露授权和用途。 |
| 报告与政策 | 默认遮盖公网 IP，设备坐标舍入到两位小数。核对隐私链接为公开 HTTPS、未保留占位符，与 Console URL 一致。确认[数据安全](data-safety.md)和[素材与文案](store-listing.md)与上传构建一致。 |

[目标 API 要求](https://support.google.com/googleplay/android-developer/answer/11926878) · [设备和网络滥用政策](https://support.google.com/googleplay/android-developer/answer/16559646)
