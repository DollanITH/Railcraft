/*------------------------------------------------------------------------------
 Copyright (c) CovertJaguar, 2011-2019
 http://railcraft.info

 This code is the property of CovertJaguar
 and may only be used with explicit written
 permission unless otherwise specified on the
 license page at http://railcraft.info/wiki/info:license.
 -----------------------------------------------------------------------------*/
package mods.railcraft.common.carts;

import net.minecraft.block.BlockRailBase;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public class EntityPOVCart extends EntityCartBasic {

    // POV drive state; existing cart and train behavior is retained.
    private static final DataParameter<Boolean> RUNNING = EntityDataManager.createKey(EntityPOVCart.class, DataSerializers.BOOLEAN);
    private static final DataParameter<Byte> GEAR = EntityDataManager.createKey(EntityPOVCart.class, DataSerializers.BYTE);
    private static final DataParameter<Boolean> REVERSE = EntityDataManager.createKey(EntityPOVCart.class, DataSerializers.BOOLEAN);

    public EntityPOVCart(World world) {
        super(world);
    }

    public EntityPOVCart(World world, double x, double y, double z) {
        super(world, x, y, z);
    }

    @Override
    protected void entityInit() {
        super.entityInit();
        dataManager.register(RUNNING, false);
        dataManager.register(GEAR, (byte) 3);
        dataManager.register(REVERSE, false);
    }

    @Override
    protected void writeEntityToNBT(NBTTagCompound compound) {
        super.writeEntityToNBT(compound);
        compound.setBoolean("povRunning", isRunning());
        compound.setByte("povGear", (byte) getGear());
        compound.setBoolean("povReverse", isReverse());
    }

    @Override
    protected void readEntityFromNBT(NBTTagCompound compound) {
        super.readEntityFromNBT(compound);
        dataManager.set(RUNNING, compound.getBoolean("povRunning"));
        dataManager.set(REVERSE, compound.getBoolean("povReverse"));
        setGear(compound.hasKey("povGear", 99) ? compound.getByte("povGear") : 3);
    }

    public boolean isRunning() {
        return dataManager.get(RUNNING);
    }

    public int getGear() {
        return dataManager.get(GEAR);
    }

    public boolean isReverse() {
        return dataManager.get(REVERSE);
    }

    private void setGear(int gear) {
        dataManager.set(GEAR, (byte) MathHelper.clamp(gear, 1, isReverse() ? 3 : 5));
    }

    public void toggleRunning() {
        dataManager.set(RUNNING, !isRunning());
    }

    public void increaseSpeed() {
        setGear(getGear() + 1);
    }

    public void decreaseSpeed() {
        setGear(getGear() - 1);
    }

    public void toggleReverse() {
        dataManager.set(REVERSE, !isReverse());
        setGear(getGear());
    }

    @Override
    public void onUpdate() {
        if (!world.isRemote && getPassengers().isEmpty())
            dataManager.set(RUNNING, false);
        super.onUpdate();
    }

    @Override
    protected void moveAlongTrack(BlockPos pos, IBlockState state) {
        if (!world.isRemote)
            applyDrag();
        super.moveAlongTrack(pos, state);
        limitGearSpeed();
    }

    @Override
    protected void applyDrag() {
        if (world.isRemote)
            return;
        motionX *= 0.9D;
        motionY = 0.0D;
        motionZ *= 0.9D;
        if (isRunning() && !getPassengers().isEmpty()) {
            double force = isReverse() ? -0.15D : 0.15D;
            double yaw = Math.toRadians(rotationYaw);
            motionX += Math.cos(yaw) * force;
            motionZ += Math.sin(yaw) * force;
        }
        limitGearSpeed();
    }

    private void limitGearSpeed() {
        double trainLimit = LinkageHandler.getInstance().getCoupledSpeedLimit(this);
        double limit;
        if (getGear() == 5)
            limit = trainLimit;
        else if (getGear() == 4)
            // Let a coupled POV cart keep up with its train, including MAX speed.
            limit = Double.isInfinite(trainLimit) ? 0.5D : trainLimit;
        else
            limit = Math.min(getGear() * 0.1D, trainLimit);
        limitHorizontalSpeed(limit);
    }

    private void limitHorizontalSpeed(double limit) {
        double speed = Math.sqrt(motionX * motionX + motionZ * motionZ);
        if (speed > limit) {
            motionX *= limit / speed;
            motionZ *= limit / speed;
        }
    }

    @Override
    public void moveMinecartOnRail(BlockPos pos) {
        limitGearSpeed();
        IBlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof BlockRailBase) {
            BlockRailBase rail = (BlockRailBase) state.getBlock();
            // Bound motion itself before movement and onMinecartPass safety checks.
            // EntityCartBasic only clamps the displacement's individual axes.
            limitHorizontalSpeed(Math.max(0.0D, Math.min(getMaxSpeed(),
                    rail.getRailMaxSpeed(world, this, pos))));
        }
        super.moveMinecartOnRail(pos);
    }

    /**
     * Checks if the entity is in range to render.
     */
    @Override
    @SideOnly(Side.CLIENT)
    public boolean isInRangeToRenderDist(double distance) {
        return CartTools.isInRangeToRenderDist(this, distance);
    }

    @Override
    public double getMountedYOffset() {
        return 0.875;
    }

    @Override
    public IRailcraftCartContainer getCartType() {
        return RailcraftCarts.BASIC;
    }
    
}
