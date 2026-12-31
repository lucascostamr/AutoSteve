package minecraftmcp.mixin;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Presses one control. Simulating its physical key would also trigger whatever else is bound to it. */
@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {
	@Accessor
	int getClickCount();

	@Accessor
	void setClickCount(int clickCount);
}
