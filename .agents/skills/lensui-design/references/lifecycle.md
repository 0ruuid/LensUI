# 会话生命周期

CREATED → OPENING → ACTIVE ⇄ EDITING → CLOSING → CLOSED。强制退出可跳过动画。导航 push、replace、reset、back；历史上限 32，使用稳定 ID 恢复行锚点，过时详情需重新校验。焦点编辑时不切页。

用 session.pageScope 管理页面任务，session.scope 管理会话任务。delay(ticks, handler)、async(supplier, thenOnOwner)、onClose(runnable) 返回可取消句柄。离页取消页面任务、未完成分页与脚本；断线、重载、传送后检查清理。无所属线程的退役路径不会执行需要玩家实体的用户代码。不可依靠关闭通知完成交易。
