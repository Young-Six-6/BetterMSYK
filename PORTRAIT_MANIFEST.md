# 竖屏 Manifest 配置

如需减少从竖屏作业列表进入详情时先横屏、再转回竖屏的闪动，请在测试宿主应用的 `AndroidManifest.xml` 中，将 `StudentHomeworkDetailActivity` 和 `StudentDtkHwDetailActivity` 的 `android:screenOrientation="landscape"` 改为 `android:screenOrientation="user"`。

改的是原应用的 Manifest，不是 BetterMSYK 模块的 Manifest。此改动只调整页面启动方向，竖屏布局仍由模块适配；宿主声明的启动方向不受模块开关控制。
