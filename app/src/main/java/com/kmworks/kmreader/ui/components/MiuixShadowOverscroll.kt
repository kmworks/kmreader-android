/*
 * Copyright 2025, compose-miuix-ui contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Adapted from Miuix 0.9.4 OverscrollFactory.kt and SpringUtils.kt.
 * The spring physics are unchanged; the placement layer does not clip, so cover/chip shadows can
 * render outside a scrollable's bounds. Miuix-internal pull-refresh locals are intentionally not used.
 */
package com.kmworks.kmreader.ui.components

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sign

/** Miuix native spring overscroll without the stock implementation's rectangular clipping layer. */
object ShadowFriendlyMiuixOverscrollFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = ShadowFriendlyMiuixOverscrollEffect()
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = 1
}

private class ShadowFriendlyMiuixOverscrollEffect : OverscrollEffect {
    private val offsetThreshold = 1f
    private var lastPlacedOffsetX = 0f
    private var offsetX = 0f
        set(value) {
            if (field != value) {
                field = value
                val rounded = round(value)
                if (rounded != lastPlacedOffsetX) {
                    lastPlacedOffsetX = rounded
                    invalidateNodePlacement?.invoke()
                }
            }
        }
    private var lastPlacedOffsetY = 0f
    private var offsetY = 0f
        set(value) {
            if (field != value) {
                field = value
                val rounded = round(value)
                if (rounded != lastPlacedOffsetY) {
                    lastPlacedOffsetY = rounded
                    invalidateNodePlacement?.invoke()
                }
            }
        }
    private var rawTouchAccumulationX = 0f
    private var rawTouchAccumulationY = 0f
    private var scrollRangeV = 0f
    private var scrollRangeH = 0f
    private val springEngineX = SpringEngine()
    private val springEngineY = SpringEngine()
    private var animationJobX: Job? = null
    private var animationJobY: Job? = null
    private var invalidateNodePlacement: (() -> Unit)? = null
    private var launchAnimation: ((suspend CoroutineScope.() -> Unit) -> Job)? = null

    override val isInProgress: Boolean
        get() = abs(offsetX) > offsetThreshold || abs(offsetY) > offsetThreshold
    override val node: DelegatableNode = ShadowFriendlyMiuixOverscrollEffectNode(this)

    private fun shouldBypassForPullToRefreshY(): Boolean = false

    private fun resetAll() {
        offsetX = 0f
        offsetY = 0f
        rawTouchAccumulationX = 0f
        rawTouchAccumulationY = 0f
    }

    private fun resetStateX() {
        offsetX = 0f
        rawTouchAccumulationX = 0f
    }

    private fun resetStateY() {
        offsetY = 0f
        rawTouchAccumulationY = 0f
    }

    private fun applyDragX(delta: Float) {
        if (delta == 0f || scrollRangeH == 0f) return
        rawTouchAccumulationX = (rawTouchAccumulationX + delta).coerceIn(-scrollRangeH, scrollRangeH)
        val normalized = min(abs(rawTouchAccumulationX) / scrollRangeH, 1f)
        offsetX = sign(rawTouchAccumulationX) * SpringMath.obtainDampingDistance(normalized, scrollRangeH)
    }

    private fun applyDragY(delta: Float) {
        if (delta == 0f || scrollRangeV == 0f) return
        rawTouchAccumulationY = (rawTouchAccumulationY + delta).coerceIn(-scrollRangeV, scrollRangeV)
        val normalized = min(abs(rawTouchAccumulationY) / scrollRangeV, 1f)
        offsetY = sign(rawTouchAccumulationY) * SpringMath.obtainDampingDistance(normalized, scrollRangeV)
    }

    private fun syncRawAccumulationFromOffsetX() {
        rawTouchAccumulationX = sign(offsetX) * SpringMath.obtainTouchDistance(offsetX, scrollRangeH)
    }

    private fun syncRawAccumulationFromOffsetY() {
        rawTouchAccumulationY = sign(offsetY) * SpringMath.obtainTouchDistance(offsetY, scrollRangeV)
    }

    private fun unwindStaleOffsetX(consumedDelta: Float) {
        if (abs(offsetX) <= offsetThreshold || consumedDelta == 0f) return
        if (rawTouchAccumulationX == 0f) syncRawAccumulationFromOffsetX()
        if (sign(rawTouchAccumulationX) != sign(consumedDelta)) return
        if (abs(rawTouchAccumulationX) <= abs(consumedDelta)) {
            resetStateX()
        } else {
            applyDragX(-consumedDelta)
        }
    }

    private fun unwindStaleOffsetY(consumedDelta: Float) {
        if (abs(offsetY) <= offsetThreshold || consumedDelta == 0f) return
        if (rawTouchAccumulationY == 0f) syncRawAccumulationFromOffsetY()
        if (sign(rawTouchAccumulationY) != sign(consumedDelta)) return
        if (abs(rawTouchAccumulationY) <= abs(consumedDelta)) {
            resetStateY()
        } else {
            applyDragY(-consumedDelta)
        }
    }

    private fun startSpringAnimationX(initialVelocity: Float = 0f) {
        if (abs(offsetX) <= offsetThreshold && initialVelocity == 0f) {
            resetStateX()
            return
        }
        animationJobX?.cancel()
        animationJobX = launchAnimation?.invoke {
            springEngineX.runSettleAnimation(
                startValue = offsetX,
                initialVelocity = initialVelocity,
                onFrame = { currentPos -> offsetX = currentPos },
                onSettle = { if (abs(offsetX) <= offsetThreshold) resetStateX() },
            )
        }
    }

    private fun startSpringAnimationY(initialVelocity: Float = 0f) {
        if (abs(offsetY) <= offsetThreshold && initialVelocity == 0f) {
            resetStateY()
            return
        }
        animationJobY?.cancel()
        animationJobY = launchAnimation?.invoke {
            springEngineY.runSettleAnimation(
                startValue = offsetY,
                initialVelocity = initialVelocity,
                onFrame = { currentPos -> offsetY = currentPos },
                onSettle = { if (abs(offsetY) <= offsetThreshold) resetStateY() },
            )
        }
    }

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset,
    ): Offset {
        if (source != NestedScrollSource.UserInput) {
            val consumed = performScroll(delta)
            if (animationJobY?.isActive != true) unwindStaleOffsetY(consumed.y)
            if (animationJobX?.isActive != true) unwindStaleOffsetX(consumed.x)
            return consumed
        }
        val bypassY = shouldBypassForPullToRefreshY()
        if (!bypassY && delta.y != 0f) {
            if (animationJobY?.isActive == true) syncRawAccumulationFromOffsetY()
            animationJobY?.cancel()
        }
        if (delta.x != 0f) {
            if (animationJobX?.isActive == true) syncRawAccumulationFromOffsetX()
            animationJobX?.cancel()
        }
        var performScrollDeltaY = delta.y
        var extraConsumedY = 0f
        if (!bypassY && abs(offsetY) > offsetThreshold && delta.y != 0f &&
            sign(delta.y) != sign(rawTouchAccumulationY)
        ) {
            val canConsume = if (abs(delta.y) >= abs(rawTouchAccumulationY)) {
                -rawTouchAccumulationY
            } else {
                delta.y
            }
            if (abs(rawTouchAccumulationY) <= abs(delta.y)) {
                resetStateY()
                performScrollDeltaY = delta.y
                extraConsumedY = canConsume
            } else {
                applyDragY(canConsume)
                performScrollDeltaY = 0f
                extraConsumedY = canConsume
            }
        }
        var performScrollDeltaX = delta.x
        var extraConsumedX = 0f
        if (abs(offsetX) > offsetThreshold && delta.x != 0f &&
            sign(delta.x) != sign(rawTouchAccumulationX)
        ) {
            val canConsume = if (abs(delta.x) >= abs(rawTouchAccumulationX)) {
                -rawTouchAccumulationX
            } else {
                delta.x
            }
            if (abs(rawTouchAccumulationX) <= abs(delta.x)) {
                resetStateX()
                performScrollDeltaX = delta.x
                extraConsumedX = canConsume
            } else {
                applyDragX(canConsume)
                performScrollDeltaX = 0f
                extraConsumedX = canConsume
            }
        }
        val adjustedDelta = Offset(performScrollDeltaX, performScrollDeltaY)
        val scrollConsumed = performScroll(adjustedDelta)
        val scrollRemaining = adjustedDelta - scrollConsumed
        if (!bypassY || animationJobY?.isActive != true) unwindStaleOffsetY(scrollConsumed.y)
        unwindStaleOffsetX(scrollConsumed.x)
        if (scrollRemaining.y != 0f && !bypassY) applyDragY(scrollRemaining.y)
        if (scrollRemaining.x != 0f) applyDragX(scrollRemaining.x)
        return Offset(
            x = extraConsumedX + scrollConsumed.x +
                (if (scrollRemaining.x != 0f) scrollRemaining.x else 0f),
            y = extraConsumedY + scrollConsumed.y +
                (if (scrollRemaining.y != 0f && !bypassY) scrollRemaining.y else 0f),
        )
    }

    override suspend fun applyToFling(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity,
    ) {
        val activeY = abs(offsetY) > offsetThreshold
        val activeX = abs(offsetX) > offsetThreshold
        val bypassY = shouldBypassForPullToRefreshY() && !activeY
        animationJobY?.cancel()
        animationJobX?.cancel()
        var performVelocity = velocity
        if (!bypassY && activeY && velocity.y != 0f) {
            if (sign(offsetY) == sign(velocity.y)) {
                startSpringAnimationY(velocity.y)
                performVelocity = Velocity(velocity.x, 0f)
            } else {
                startSpringAnimationY(velocity.y)
                performVelocity = Velocity(velocity.x, velocity.y / 2.13333f)
            }
        }
        if (activeX && velocity.x != 0f) {
            if (sign(offsetX) == sign(velocity.x)) {
                startSpringAnimationX(velocity.x)
                performVelocity = Velocity(0f, velocity.y)
            } else {
                startSpringAnimationX(velocity.x)
                performVelocity = Velocity(velocity.x / 2.13333f, velocity.y)
            }
        }
        val consumed = performFling(performVelocity)
        val remaining = performVelocity - consumed
        if (!bypassY) startSpringAnimationY(remaining.y / 1.53333f)
        startSpringAnimationX(remaining.x / 1.53333f)
    }

    private class ShadowFriendlyMiuixOverscrollEffectNode(
        private val effect: ShadowFriendlyMiuixOverscrollEffect,
    ) : Modifier.Node(), CompositionLocalConsumerModifierNode, LayoutModifierNode {
        override fun onAttach() {
            super.onAttach()
            updateScrollRange()
            effect.launchAnimation = { block -> coroutineScope.launch(block = block) }
            effect.invalidateNodePlacement = { invalidatePlacement() }
        }

        override fun onDetach() {
            super.onDetach()
            effect.launchAnimation = null
            effect.invalidateNodePlacement = null
            effect.resetAll()
        }

        private var cachedDensity: Density? = null
        private var cachedWindowInfo: WindowInfo? = null

        private fun updateScrollRange() {
            val density = currentValueOf(LocalDensity)
            val windowInfo = currentValueOf(LocalWindowInfo)
            if (density == cachedDensity && windowInfo == cachedWindowInfo) return
            cachedDensity = density
            cachedWindowInfo = windowInfo
            with(density) {
                effect.scrollRangeV = windowInfo.containerDpSize.height.toPx()
                effect.scrollRangeH = windowInfo.containerDpSize.width.toPx()
            }
        }

        override fun MeasureScope.measure(
            measurable: Measurable,
            constraints: Constraints,
        ): MeasureResult {
            updateScrollRange()
            val placeable = measurable.measure(constraints)
            return layout(placeable.width, placeable.height) {
                placeable.placeWithLayer(0, 0) {
                    translationX = round(effect.offsetX)
                    translationY = round(effect.offsetY)
                    // The only intentional divergence from Miuix: let shadows escape the layer.
                    clip = false
                }
            }
        }
    }
}

private object SpringMath {
    const val MAX_FRAME_DELTA_SECONDS = 0.016f
    const val MIN_FRAME_DELTA_SECONDS = 0.001f
    const val HIGH_VELOCITY_THRESHOLD = 5000.0
    const val CRITICAL_DAMPING_RATIO = 1.0f
    const val STANDARD_SPRING_PERIOD = 0.4f
    const val SLOWER_SPRING_PERIOD_FOR_HIGH_VELOCITY = 0.55f

    fun obtainDampingDistance(normalizedInput: Float, range: Float): Float {
        val x = max(0.0f, min(normalizedInput, 1.0f)).toDouble()
        val dampedFactor = x - x.pow(2.0) + x.pow(3.0) / 3.0
        return (dampedFactor * range).toFloat()
    }

    fun obtainTouchDistance(currentPixelOffset: Float, range: Float): Float {
        var absPixelOffset = abs(currentPixelOffset)
        val absMaxOffset = abs(obtainDampingDistance(1f, range))
        if (absPixelOffset <= 0f) return 0f
        if (absPixelOffset >= absMaxOffset) absPixelOffset = absMaxOffset
        val base = range - 3.0 * absPixelOffset
        val part2 = range.toDouble().pow(2.0 / 3.0) * sign(base) * abs(base).pow(1.0 / 3.0)
        return (range - part2).toFloat()
    }
}

private class SpringOperator(dampingRatio: Float, naturalPeriod: Float) {
    private val dampingCoefficient: Double
    private val stiffnessOverMass: Double

    init {
        val angularFrequency = 2.0 * PI / naturalPeriod
        stiffnessOverMass = angularFrequency * angularFrequency
        dampingCoefficient = 2.0 * dampingRatio * angularFrequency
    }

    fun updateVelocity(
        currentVelocity: Double,
        deltaTime: Float,
        currentPosition: Double,
        targetPosition: Double,
    ): Double {
        val velocityDecayFactor = 1.0 - dampingCoefficient * deltaTime
        val velocityIncreaseFromSpring =
            stiffnessOverMass * (targetPosition - currentPosition) * deltaTime
        return currentVelocity * velocityDecayFactor + velocityIncreaseFromSpring
    }
}

private class SpringEngine {
    private var springOperator: SpringOperator? = null
    private var velocity = 0.0
    var currentPos = 0.0
        private set
    private var targetPos = 0.0
    private var initialPos = 0.0
    private var initialVelocity = 0.0

    private fun isAtEquilibrium(): Boolean {
        if (initialPos < targetPos && currentPos > targetPos) return true
        if (initialPos <= targetPos || currentPos >= targetPos) {
            return (initialPos == targetPos && sign(initialVelocity) != sign(currentPos)) ||
                abs(currentPos - targetPos) < 1.0
        }
        return true
    }

    fun start(startValue: Float, targetValue: Float, initialVel: Float) {
        currentPos = startValue.toDouble()
        initialPos = startValue.toDouble()
        this.targetPos = targetValue.toDouble()
        velocity = initialVel.toDouble()
        initialVelocity = initialVel.toDouble()
        springOperator = SpringOperator(
            SpringMath.CRITICAL_DAMPING_RATIO,
            if (abs(initialVel) > SpringMath.HIGH_VELOCITY_THRESHOLD) {
                SpringMath.SLOWER_SPRING_PERIOD_FOR_HIGH_VELOCITY
            } else {
                SpringMath.STANDARD_SPRING_PERIOD
            },
        )
    }

    fun step(deltaTime: Float): Boolean {
        val operator = springOperator ?: return false
        val dt = deltaTime.coerceIn(
            SpringMath.MIN_FRAME_DELTA_SECONDS,
            SpringMath.MAX_FRAME_DELTA_SECONDS,
        )
        velocity = operator.updateVelocity(velocity, dt, currentPos, targetPos)
        currentPos += dt * velocity
        if (isAtEquilibrium()) {
            currentPos = targetPos
            velocity = 0.0
            return true
        }
        return false
    }
}

private suspend fun SpringEngine.runSettleAnimation(
    startValue: Float,
    targetValue: Float = 0f,
    initialVelocity: Float,
    onFrame: (currentPos: Float) -> Unit,
    onSettle: () -> Unit,
) {
    start(startValue, targetValue, initialVelocity)
    var lastFrameTimeNanos = -1L
    var isFinished = false
    try {
        while (!isFinished && currentCoroutineContext().isActive) {
            isFinished = withFrameNanos { frameTimeNanos ->
                if (lastFrameTimeNanos == -1L) {
                    lastFrameTimeNanos = frameTimeNanos
                    return@withFrameNanos false
                }
                val dt = (frameTimeNanos - lastFrameTimeNanos) / 1_000_000_000f
                lastFrameTimeNanos = frameTimeNanos
                val finished = step(dt)
                onFrame(currentPos.toFloat())
                finished
            }
        }
    } finally {
        onSettle()
    }
}
