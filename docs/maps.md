# 在自己的私有副本接入高德 Android 地图 SDK

[返回首页](../README.md) · [English](maps.en.md)

本仓库只实现离线地图。下面是独立开发指南，单独填写 Key 不会启用在线地图。请在仓库外新建私有副本，移除指向公共项目的推送地址。不要提交配置、签名文件、构建日志或含 Key 的 APK。

## 1. 准备 Android Key

先运行纯离线版，确保定位和地图正常。为私有副本选择独立的 applicationId。用 `./gradlew :app:signingReport` 查看调试签名 SHA-1，发布时须核对实际安装包的签名证书。不要分享签名文件或密码。

在[高德控制台](https://console.amap.com/)创建应用，按[官方申请流程](https://lbs.amap.com/api/android-sdk/guide/create-project/get-key)选择 Android 平台，填入实际 applicationId 和对应证书的 SHA-1。调试和发布签名可能不同。检查[服务条款](https://lbs.amap.com/pages/terms/)及[计费说明](https://lbs.amap.com/pages/base_service_price)。

## 2. 仅在私有构建中配置

按[官方工程配置](https://lbs.amap.com/api/android-sdk/guide/create-project/android-studio-create-project)选用兼容的地图 SDK 并固定依赖版本，按所选版本配置权限、原生库及混淆。联网底图需要在 manifest 根元素下声明 android.permission.INTERNET。将 `PRIVATE_MAP_KEY=你自己的值` 放在用户目录的 `.gradle/gradle.properties` 中，再把下列示例合并到私有副本相应位置。

```kotlin
// app/build.gradle.kts • private copy only
android {
    defaultConfig {
        manifestPlaceholders["mapKey"] =
            providers.gradleProperty("PRIVATE_MAP_KEY").orNull
                ?: error("Set PRIVATE_MAP_KEY outside the repository")
    }
}
```

```xml
<!-- Inside <application> in app/src/main/AndroidManifest.xml -->
<meta-data android:name="com.amap.api.v2.apikey" android:value="${mapKey}" />
```

本地注入只避免把值提交到 Git。编译后的 Android 客户端可能被读取。请限制包名和签名、监测用量，发生泄露时立即在平台更换 Key。需要保密的服务端凭据不能放进手机应用。

## 3. 接入地图视图

1. 查看 [MapBackend.kt](../app/src/main/kotlin/cn/travelmeter/MapBackend.kt) 和 [MapData](../app/src/main/kotlin/cn/travelmeter/MapPage.kt)。保留 LocalMap(data) 作为拒绝授权、无网或加载失败时的回退。
2. 按[隐私合规指南](https://lbs.amap.com/api/compliance-center/check-and-reference/sdkhgsy)披露数据用途，获得同意后按实际状态调用隐私接口，之后才初始化地图。在 Compose 中用 AndroidView 托管 [MapView](https://lbs.amap.com/api/android-sdk/guide/create-map/show-map)，转发生命周期、状态保存和销毁，避免逐次定位重建地图。
3. 匹配、存储、导出统一保留 WGS84。仅在显示层将当前位置、轨迹各段、铁路和设施按[官方坐标转换](https://lbs.amap.com/api/android-sdk/guide/computing-equipment/coordinate-transformation/)转换到 SDK 需要的坐标系。缓存静态几何，避免重复偏移。移动视角时更新可见覆盖物，手动拖动暂停跟随。
4. 核对拒绝同意、飞行模式、断网、屏幕旋转和历史轨迹。用已知站点检查标记、线路和底图对齐。鉴权失败先检查合并后的清单、包名、证书及服务权限。请勿在公开 Issue 中粘贴 Key。
