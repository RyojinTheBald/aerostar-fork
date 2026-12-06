package com.bega.aerostarcomp.mixin;

import com.bega.aerostarcomp.block.AeroStarCompBlocks;
import com.bega.aerostarcomp.travel.Worlds;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.contraptions.AssemblyException;
import dev.simulated_team.simulated.content.blocks.physics_assembler.PhysicsAssemblerBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PhysicsAssemblerBlockEntity.class)
public abstract class PhysicsAssemblerBlockEntityMixin {
   /**
    * In an orbit that pulls on ships, no Physics Assembler of either kind will take a ship apart. Taken
    * apart, a ship becomes ordinary blocks, and those do not fall: it would be a way to stay there for
    * nothing. The refusal shows on the assembler like its other ones.
    */
   @Inject(method = "throwDisassemblyExceptions", at = @At("HEAD"))
   private void aerostarcomp$noDisassemblyWhereShipsArePulled(CallbackInfo ci) throws AssemblyException {
      BlockEntity self = (BlockEntity)(Object)this;
      Level level = self.getLevel();
      if (level != null && Worlds.shipGravity(Worlds.byDimension(level.dimension())) > 0.0) {
         throw new AssemblyException(Component.translatable("aerostarcomp.assembler.pulled"));
      }
   }

   @ModifyExpressionValue(method = "throwDisassemblyExceptions", at = @At(value = "INVOKE", target = "Ljava/lang/Boolean;booleanValue()Z"))
   private boolean aerostarcomp$allowOrbitalMidAirDisassembly(boolean disallowMidAir) {
      if (!disallowMidAir) {
         return false;
      }

      // Through Object, because the compiler cannot know the mixin ends up inside a block entity.
      BlockEntity self = (BlockEntity)(Object)this;
      Level level = self.getLevel();
      return level != null && level.getBlockState(self.getBlockPos()).is((Block)AeroStarCompBlocks.ORBITAL_PHYSICS_ASSEMBLER.get()) ? false : disallowMidAir;
   }
}
