package autosteve.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import autosteve.AutoSteve;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	/** The user talks to the model in another window, and the game must go on meanwhile. */
	@ModifyExpressionValue(method = "pauseIfInactive",
			at = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;pauseOnLostFocus:Z"))
	private boolean keepRunningForTheModel(boolean pauseOnLostFocus) {
		return pauseOnLostFocus && !AutoSteve.modelInControl();
	}
}
