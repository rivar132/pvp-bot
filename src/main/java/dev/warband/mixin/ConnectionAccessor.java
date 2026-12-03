package dev.warband.mixin;

import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Technique from Carpet mod (MIT, gnembon). */
@Mixin(Connection.class)
public interface ConnectionAccessor {
    @Accessor("channel")
    void warband$setChannel(Channel channel);
}
