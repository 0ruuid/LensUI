import com.hiusers.mc.lensui.LensSession;
import com.hiusers.mc.lensui.LensActionOptions;
import com.hiusers.mc.lensui.LensActionPolicy;
import com.hiusers.mc.lensui.LensLockScope;
import com.hiusers.mc.lensui.LensUI;
import org.bukkit.entity.Player;

/** Compile against the published JAR, not Kotlin source or the TabooLib classpath. */
final class ConsumerCheck {
    LensSession open(Player player) {
        return LensUI.open(player, "augments:main", options -> options
            .data("level", player.getLevel())
            .data("remaining", 0)
            .on("choose", event -> {
                if (event.getItemId() != null) event.getSession().close();
            })
            .on("skip", event -> event.getSession().close()));
    }
}

final class AuctionConsumer {
    LensSession open(Player player) {
        return LensUI.open(player, "auction:main", options -> {
            options.pagedSource("auction", request ->
                new com.hiusers.mc.lensui.LensPage(java.util.List.of(
                    java.util.Map.of("id","diamond","name","Diamond","stock",25))));
            options.beforeValueChange("amount", event -> {
                if ("0".equals(event.getNewValue())) event.cancel();
            });
            options.onActionAsync("bid", new LensActionOptions(LensActionPolicy.IGNORE, LensLockScope.CUSTOM,
                8000L, intent -> intent.getComponentId() + ":" + intent.getRowId()), intent ->
                java.util.concurrent.CompletableFuture.completedFuture(java.util.Map.of("bid", "accepted")));
            options.onActionAsync("buy", intent ->
                java.util.concurrent.CompletableFuture.completedFuture(java.util.Map.of("status","ok")));
        });
    }
    void confirm(LensSession session) {
        var modal = session.showModal("confirm-purchase", options -> options.data("price", 100));
        modal.onResult(result -> {
            if (result.getConfirmed()) session.update("quantity", result.intValue("amount"));
        });
        session.showPopover("order-help", options -> options.anchor("info").offset(0, 4));
        session.getOverlays().closeTop();
    }

    void change(LensSession session) {
        session.batch(data -> data.patchRow("auction","diamond",java.util.Map.of("stock",24)));
        session.getPageScope().delay(1, s -> s.getSources().get("auction").refresh());
    }
}

final class PresentationConsumer {
    LensSession open(Player player) {
        return LensUI.open(player, "journey", options -> options.viewport(1280, 720, 3));
    }

    void result(LensSession session, boolean ok) {
        if (session.setUiState("details", "true") && "true".equals(session.uiState("details"))) {
            session.feedback(ok);
        }
    }
}
