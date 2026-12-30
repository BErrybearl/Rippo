# 第三方组件声明

以下列出 Rippo 通过公开依赖独立接入的第三方开源组件，各组件适用其各自的许可证，版权归原作者所有。

## 洁净室说明

- Rippo 的业务实现与视觉素材独立编写、绘制；未复制、改写或反编译其他第三方微博客户端的源码、资源或安装包。
- 第三方组件仅作为标准库或公开依赖使用，不代表其作者与 Rippo 存在合作、背书或从属关系。
- 发布前按最终锁定的依赖版本复核直接与传递依赖，并随包保留相应许可证文本；本表随依赖清单同步更新。

## 组件清单

| 组件 | 主要用途 | 许可证 | 使用与洁净室状态 |
|---|---|---|---|
| Kotlin | 应用与测试代码语言 | Apache-2.0 | 使用官方发布版本；业务代码独立编写 |
| Jetpack Compose / AndroidX | 声明式界面与 Android 基础能力 | Apache-2.0 | 使用官方 AndroidX 依赖；界面与图标独立实现 |
| OkHttp | HTTPS 请求与拦截器 | Apache-2.0 | 通过公开 API 接入网络层 |
| kotlinx.serialization | JSON 序列化 | Apache-2.0 | DTO 与解析逻辑独立编写 |
| Coil 3 | 图片与 GIF 加载 | Apache-2.0 | 作为图片加载依赖使用；不引入其他客户端素材 |
| AndroidX Media3 | 视频播放 | Apache-2.0 | 使用标准 ExoPlayer 能力；不引入 FFmpeg 或 libmpv |
| Room | 本地 SQLite 数据访问 | Apache-2.0 | 实体、查询与迁移独立设计 |
| DataStore | 偏好设置存储 | Apache-2.0 | 键值与备份格式独立定义 |
| Robolectric | JVM 单元测试 | MIT | 仅测试依赖，不进入发布 APK；测试用例与夹具独立编写 |

许可证以组件随附文件及上游发布信息为准。
