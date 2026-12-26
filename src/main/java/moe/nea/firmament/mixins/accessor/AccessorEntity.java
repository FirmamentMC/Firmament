package moe.nea.firmament.mixins.accessor;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Entity.class)
public interface AccessorEntity {
	/**
	 * {@link Entity#getId()} throws {@link IllegalStateException} if {@link Entity#id} is {@code 0}.
	 * @return {@link Entity#id}
	 */
	@Accessor("id")
	int getRawId_Firmament();
}
