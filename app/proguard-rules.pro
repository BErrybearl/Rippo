# ProGuard / R8 rules for Rippo
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*
-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------------------
# kotlinx.serialization 保护（W0-5）
#
# 坑：kotlinx.serialization 的编译器插件为每个 @Serializable 类生成
# `Xxx$$serializer` 类与 `Xxx.Companion.serializer()`，`Json.decodeFromString<T>()`
# 这类 reified 调用在运行期靠 Companion 反射查找 serializer。R8 全模式
# （isMinifyEnabled + proguard-android-optimize）会把这些“只被反射触达”的
# 生成类当死代码裁掉/改名，Release 包即抛 SerializationException 或
# NoSuchMethodError，Debug 包（不走 R8）却一切正常 —— 必须显式 -keep。
#
# 原则：只 keep 序列化真正需要触达的入口，不做 `-keep class dev.rippo.app.** { *; }`
# 那种整包无差别保留（会显著增包并让优化失效）；Compose/Room/DataStore/
# kotlinx.serialization 库自身的 consumer 规则继续由各自 AAR 提供。
# ---------------------------------------------------------------------------

# 所有 @Serializable 类的 Companion 入口（serializer() 查找的落点）
-keepclassmembers class dev.rippo.app.** { *** Companion; }

# 生成的序列化器实现类（$$serializer）整体保留，防止被裁剪或改名
-keepclassmembers class dev.rippo.app.**$$serializer { *; }
-keep class **$$serializer { *; }

# @Serializable 模型根类：只保留被 kotlinx.serialization 标注的序列化根类及其成员
# （字段名即 JSON 键名，必须原样保留）。不再整包 -keep domain.model.**，未标注的
# 辅助类与无用成员交由 R8 正常裁剪/混淆，避免一刀切撑大 Release 包。
-keep @kotlinx.serialization.Serializable class dev.rippo.app.domain.model.** { *; }

# 模型内枚举由 @Serializable 根类按 name() 序列化（偏好 / 备份 / 筛选规则），
# 只保留这些枚举类及常量名，跨版本升级时已落盘的枚举字符串才不会失效。
-keep enum dev.rippo.app.domain.model.** { *; }

# 序列化库侧的必要兜底：仅抑制缺失类警告，不整包 keep kotlinx.serialization
# （其余交给库自带 consumer 规则，避免无差别保留撑大包体）。
-dontwarn kotlinx.serialization.**
