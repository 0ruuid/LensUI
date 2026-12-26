import com.hiusers.mc.lensui.LensSession;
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
