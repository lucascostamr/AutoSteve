package autosteve.mixin;

import autosteve.AutoSteve;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
	/** The game lets go by itself when a menu or the chat opens, which would shoot a bow the model has drawn. */
	@Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
	private void putTheBowAwayInstead(CallbackInfo info) {
		if (AutoSteve.stopBowFromFiring()) {
			info.cancel();
		}
	}
}
