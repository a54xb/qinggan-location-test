# CarPlay 辅助工具

这是一个独立的 Android 辅助应用，面向 AutoKit / CarPlay 使用场景。

## 安全边界
- 独立包名：`com.autokit.assistant`
- 不替换、不修改 AutoKit（`cn.manstep.phonemirrorBox`）。
- 不需要 Root，不刷机，不向 AutoKit 或 iPhone 注入定位数据。
- 当前定位功能只记录 Android 系统实际回调的位置，用于诊断；不代表 CarPlay 正在使用该定位源，也不承诺修正导航延迟。

## 构建
GitHub Actions 工作流：`.github/workflows/autokit-assistant.yml`
成功构建后会上传 `CarPlay-Assistant-debug` artifact。
