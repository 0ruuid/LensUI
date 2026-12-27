# 弹窗与浮层

确认操作用 `modals`；按钮旁的选单用 `popovers`；只读说明用 `tooltip`。三者复用当前会话，禁止使用 Minecraft Dialog 或新增游戏容器。参考[交易所](../assets/auction.json)。

## 声明

在屏幕根部声明，`content` 是常规容器树。根容器固定宽高，不设坐标、锚点或轴心。子组件照常布局。每个浮层的组件 ID、数据和输入状态独立。

```json
{
  "overlayLimit": 3,
  "modals": {
    "confirm": {
      "backdrop": "#88000000",
      "dismissOnOutside": false,
      "content": {
        "type": "panel", "id": "box", "w": 160, "h": 72,
        "children": [
          {"type":"text","id":"question","w":160,"h":32,"text":"确认继续？"},
          {"type":"button","id":"cancel","x":8,"y":40,"w":68,"h":22,"text":"取消","action":"dismiss"},
          {"type":"button","id":"yes","x":84,"y":40,"w":68,"h":22,"text":"确认","action":"resolve:confirm"}
        ]
      }
    }
  }
}
```

- 入口动作：`modal:confirm` 或 `popover:menu`。在列表中打开时用 `${row.id}`、`${row.price}` 等读取触发行快照。浮层自己的模板仍用 `${item.*}`。
- Modal 居中，遮罩为 `#AARRGGBB`。Popover 的 `anchor` 默认是触发组件；`placement` 支持 bottom-start、bottom-end、top-start、top-end、left、right。`offset` 默认为 [0, 4]。超出边缘自动翻转并限制在画布内。
- 浮层级 `enter` 和 `leave` 是关键帧数组，支持 tick、x、y、scale、alpha、easing。默认进入 4 刻、退出 3 刻。不要与组件自身的同名过渡对象混用。
- 顶层独占输入。外部点击不穿透，Popover 默认关闭，Modal 默认保持。显式提供关闭入口。编辑时先结束编辑，F / Shift 仅退出顶层；页面切换移除全部浮层。
- 用 `resolve:confirm` 确认，`resolve:<id>` 返回自定义结果，`dismiss` 取消。可设置 `onConfirm: "emit:buy"` 将确认转为业务动作。只选一个交易入口，不在回调、脚本和事件中重复结算。
- 每个屏幕最多 16 个 Modal 和 16 个 Popover，栈深 1–3，同一 ID 不重复入栈。页面和浮层共享绘制预算。优先使用小型弹窗，避免嵌套完整页面。
- Kether：`lens-modal confirm`、`lens-popover menu`、`lens-resolve confirm`、`lens-dismiss`。屏幕钩子 `overlayOpen`、`overlayClose`、`overlayResult`，可读 `&overlay`、`&result`、`&resultReason` 和 `&result_amount` 等返回字段。

## 验收

检查打开和退出动画期间连续点击、遮罩外点击、滚轮与拖动隔离、嵌套返回、输入草稿、锚点消失、价格变化与超时回写。交易必须在服务端重新验证价格、数量和权限。HTML 仅预览布局。
