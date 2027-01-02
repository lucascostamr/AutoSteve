package autosteve.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** For a click that goes through the same code as the real mouse's, which mods listen to. */
@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {
	@Accessor("xpos")
	void setXpos(double x);

	@Accessor("ypos")
	void setYpos(double y);

	@Invoker("onPress")
	void press(long window, int button, int action, int modifiers);
}
