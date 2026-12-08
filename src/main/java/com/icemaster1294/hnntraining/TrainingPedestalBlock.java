package com.icemaster1294.hnntraining;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.network.NetworkHooks;

public class TrainingPedestalBlock extends BaseEntityBlock {
    /** Matches the custom model: wide base, narrow column, wide top plate. */
    private static final VoxelShape SHAPE = Shapes.or(
        Block.box(1, 0, 1, 15, 5, 15),
        Block.box(5, 5, 5, 11, 12, 11),
        Block.box(2, 12, 2, 14, 15, 14));

    public TrainingPedestalBlock() {
        super(Properties.of().mapColor(MapColor.COLOR_BLACK).strength(5.0f, 1200.0f).requiresCorrectToolForDrops()
            .noOcclusion().lightLevel(state -> 5));
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TrainingPedestalBE(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, HnnTraining.PEDESTAL_BE.get(), TrainingPedestalBE::tick);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof TrainingPedestalBE be && player instanceof ServerPlayer sp) {
            be.revalidate();
            NetworkHooks.openScreen(sp, be, pos);
        }
        return InteractionResult.CONSUME;
    }

    /** Cannot be mined while a fight runs (creative breaking is stopped in TrainingEvents). */
    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof TrainingPedestalBE be && be.isBusy()) return 0.0f;
        return super.getDestroyProgress(state, player, level, pos);
    }

    /** Pistons cannot move it. */
    @Override
    public PushReaction getPistonPushReaction(BlockState state) {
        return PushReaction.BLOCK;
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!level.isClientSide && !state.is(newState.getBlock())) { // the client's predicted removal must not drop anything
            if (level.getBlockEntity(pos) instanceof TrainingPedestalBE be) {
                be.abortFight();
                be.dropContents();
            }
        }
        super.onRemove(state, level, pos, newState, moving);
    }
}
