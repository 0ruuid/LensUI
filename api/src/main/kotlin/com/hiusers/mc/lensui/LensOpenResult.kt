package com.hiusers.mc.lensui

enum class LensOpenFailure(val message: String) {
    NOT_READY("LensUI 尚未就绪"),
    PLAYER_UNAVAILABLE("玩家当前无法打开界面"),
    NO_PERMISSION("需要 lensui.open 权限"),
    UNKNOWN_SCREEN("未知界面"),
    ALREADY_OPEN("已有界面正在打开或使用"),
    INVENTORY_OPEN("请先关闭当前容器并放下光标上的物品"),
    UNSTABLE_POSITION("请在安全位置站稳后重试"),
    UNSUPPORTED_PROTOCOL("无法识别客户端协议或该版本不受支持"),
    RESOURCE_PACK_REQUIRED("请先应用服务器使用的 LensUI 资源包"),
    RENDERER_UNAVAILABLE("当前视角或渲染配置不支持这个界面"),
    MISSING_SOURCE("此界面需要业务插件注册分页数据源"),
    CANCELLED("打开界面已取消"),
    START_FAILED("界面启动失败，请查看服务端日志"),
}

class LensOpenResult internal constructor(val session: LensSession?, val failure: LensOpenFailure?)
