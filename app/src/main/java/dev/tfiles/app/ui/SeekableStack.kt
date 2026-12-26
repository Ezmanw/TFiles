package dev.tfiles.app.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Shows the last entry of [stack]. New entries slide in, and the back gesture drags the current one
 * away under the finger, so letting go early puts it back. Each entry keeps its scroll position
 * until it leaves the stack.
 */
@Composable
fun SeekableStack(
    stack: List<String>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    content: @Composable (String) -> Unit,
) {
    val current = stack.last()
    val seek = remember { SeekableTransitionState(current) }
    val scope = rememberCoroutineScope()
    val saved = rememberSaveableStateHolder()
    // Depth decides the direction. Entries keep theirs after being popped, for their way out.
    val depths = remember { mutableMapOf<String, Int>() }
    stack.forEachIndexed { index, entry -> depths[entry] = index }

    LaunchedEffect(current) {
        if (seek.currentState != current || seek.targetState != current) seek.animateTo(current)
        (depths.keys - stack.toSet()).forEach {
            depths.remove(it)
            saved.removeState(it)
        }
    }

    PredictiveBackHandler(enabled = backEnabled && stack.size > 1) { events ->
        val previous = stack[stack.size - 2]
        try {
            events.collect { seek.seekTo(it.progress, previous) }
            onBack()
        } catch (e: CancellationException) {
            scope.launch {
                if (seek.targetState == previous) {
                    animate(seek.fraction, 0f) { value, _ -> scope.launch { if (seek.targetState == previous) seek.seekTo(value, previous) } }
                    seek.snapTo(current)
                }
            }
            throw e
        }
    }

    val motion = MaterialTheme.motionScheme
    val transition = rememberTransition(seek, label = "stack")
    transition.AnimatedContent(
        modifier = modifier,
        transitionSpec = {
            val forward = (depths[targetState] ?: 0) >= (depths[initialState] ?: 0)
            val enter = fadeIn(motion.defaultEffectsSpec())
            val exit = fadeOut(motion.fastEffectsSpec())
            val transform = if (forward) {
                (slideInHorizontally(motion.defaultSpatialSpec()) { it / 3 } + enter) togetherWithExit
                    (slideOutHorizontally(motion.defaultSpatialSpec()) { -it / 5 } + scaleOut(motion.defaultSpatialSpec(), 0.96f) + exit)
            } else {
                (slideInHorizontally(motion.defaultSpatialSpec()) { -it / 5 } + scaleIn(motion.defaultSpatialSpec(), 0.96f) + enter) togetherWithExit
                    (slideOutHorizontally(motion.defaultSpatialSpec()) { it / 3 } + exit)
            }
            ContentTransform(
                transform.first,
                transform.second,
                targetContentZIndex = if (forward) 1f else -1f,
                sizeTransform = SizeTransform(clip = false),
            )
        },
    ) { entry ->
        saved.SaveableStateProvider(entry) { content(entry) }
    }
}

private infix fun <A, B> A.togetherWithExit(exit: B): Pair<A, B> = this to exit
