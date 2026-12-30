# 发布签名与轻量安装包指引

本指引用于在本地生成 Rippo 正式包：仅含 `arm64-v8a`，启用 R8 压缩与资源裁剪，并把 APK 体积控制在 **8～15 MB**。

## 1. 密钥安全边界

- 发布密钥和密码只保存在本机，不提交 Git，不写进脚本、截图、日志或聊天记录。
- 仓库根目录 `.gitignore` 应包含以下规则；若缺少 `keystore.properties`，先补上再创建本地配置：

```gitignore
keystore.properties
*.jks
*.keystore
*.p12
```

- 创建后运行 `git check-ignore -v keystore.properties` 和 `git status --short`，确认配置和密钥库未被跟踪。

## 2. 创建本地密钥库

使用 JDK 自带的 `keytool`，按提示交互输入密码，不要把密码直接写进命令：

```powershell
keytool -genkeypair -v -keystore rippo-release.jks -alias rippo -keyalg RSA -keysize 4096 -validity 10000
```

密钥库应放在仓库外的安全目录，或确认已被忽略后临时放在本地。随后在仓库根目录创建 `keystore.properties`（只留本机，永不提交）：

```properties
storeFile=rippo-release.jks
storePassword=替换为密钥库密码
keyAlias=rippo
keyPassword=替换为密钥密码
```

`storeFile` 可写相对项目根的路径，也可写本机绝对路径；不要把真实值发到公开位置。

## 3. 配置 Release 构建

在 `app/build.gradle.kts` 中读取本地签名配置，并开启以下选项。下面是核心示意，具体 DSL 写法以当前 Android Gradle Plugin 版本为准：

```kotlin
import java.util.Properties

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

android {
    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.isFile) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a")
            isUniversalApk = false
        }
    }
}
```

必须保留 `isMinifyEnabled = true`、`isShrinkResources = true` 和仅 `arm64-v8a` 的 ABI 限制。不要为缺省签名悄悄回退到调试密钥；缺少本地配置时，Release 构建应明确失败。

## 4. 构建与验包

在仓库根目录执行干净构建：

```powershell
.\gradlew.bat :app:clean :app:assembleRelease --console=plain
```

其他系统使用 `./gradlew :app:clean :app:assembleRelease --console=plain`。构建日志应出现 R8 压缩与资源裁剪任务。APK 输出到 `app/build/outputs/apk/release/`，文件名应包含 `arm64-v8a`（有产品风味时还会带风味名）。

可用 Android Studio 的 **Build → Analyze APK** 检查：

1. `lib/` 下只应存在 `lib/arm64-v8a/`，不得混入其他 ABI。
2. 确认 APK 已使用上述发布密钥签名；也可用 Android SDK 的 `apksigner verify --verbose <apk>` 验证。
3. 用新密钥签名的首版与后续版本必须始终使用同一密钥库，否则无法覆盖升级。

## 5. 检查体积预算

在 PowerShell 中运行（按实际 APK 文件名调整筛选条件）：

```powershell
$apk = Get-ChildItem -LiteralPath app/build/outputs/apk/release -Filter *.apk |
    Where-Object Name -Match 'arm64-v8a' |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1
$sizeMb = [math]::Round($apk.Length / 1MB, 2)
"{0}: {1} MB" -f $apk.Name, $sizeMb
```

判定标准：

- **8.00～15.00 MB**：符合正式包目标。
- **超过 15.00 MB**：不通过，先定位新增资源、原生库或未裁剪依赖再发布。
- **低于 8.00 MB**：未超预算，早期里程碑可接受；记录实际体积，不必为凑数增加内容。

## 6. 发布前检查

- `git status --short` 中没有 `keystore.properties`、`*.jks`、`*.keystore` 或 `*.p12`。
- Release 构建使用 R8、资源裁剪和 `arm64-v8a` 限定，且已正确签名。
- APK 体积在 8～15 MB 内；若超出，先完成瘦身再发布。
