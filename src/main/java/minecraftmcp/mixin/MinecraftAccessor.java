package minecraftmcp.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Minecraft.class)
public interface MinecraftAccessor {
	/** Ticks until a held use key clicks again. */
	@Accessor("rightClickDelay")
	void setRightClickDelay(int ticks);
}
