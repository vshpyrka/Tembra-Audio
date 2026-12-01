package audio.tembra.ui.curve

import androidx.compose.ui.graphics.Path
import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.curve.SegmentKind

/**
 * Rewrites [path] as this curve on the screen (feature 013, contracts/curve-toolkit.md §B; spec FR-039, research R4):
 * the path is rewound, which keeps its storage, and every segment is added as itself through [transform], a straight
 * one with `lineTo`, a quadratic one with `quadraticTo` and a cubic one with `cubicTo`. The path is the caller's: one
 * per curve, remembered and written again in the draw scope each frame, so drawing a curve allocates nothing. A curve
 * without points leaves the path empty.
 */
internal fun Curve.writeTo(path: Path, transform: PlotTransform) {
    write(path, transform, segmentCount, pointCount, { kind(it) }, { x(it) }, { y(it) })
}

/** Rewrites [path] as this scratch curve on the screen, as [Curve.writeTo] does for a finished one. */
internal fun MutableCurve.writeTo(path: Path, transform: PlotTransform) {
    write(path, transform, segmentCount, pointCount, { kind(it) }, { x(it) }, { y(it) })
}

/** The one writer behind both curve types, which share their shape and no supertype; inlined, so no lambda is made. */
private inline fun write(
    path: Path,
    transform: PlotTransform,
    segmentCount: Int,
    pointCount: Int,
    kind: (segment: Int) -> SegmentKind,
    x: (point: Int) -> Float,
    y: (point: Int) -> Float,
) {
    path.rewind()
    if (pointCount == 0) return
    path.moveTo(transform.pixelX(x(0)), transform.pixelY(y(0)))
    var point = 1
    for (segment in 0 until segmentCount) {
        val segmentKind = kind(segment)
        when (segmentKind) {
            SegmentKind.Line -> path.lineTo(transform.pixelX(x(point)), transform.pixelY(y(point)))
            SegmentKind.Quad -> path.quadraticTo(
                transform.pixelX(x(point)),
                transform.pixelY(y(point)),
                transform.pixelX(x(point + 1)),
                transform.pixelY(y(point + 1)),
            )
            SegmentKind.Cubic -> path.cubicTo(
                transform.pixelX(x(point)),
                transform.pixelY(y(point)),
                transform.pixelX(x(point + 1)),
                transform.pixelY(y(point + 1)),
                transform.pixelX(x(point + 2)),
                transform.pixelY(y(point + 2)),
            )
        }
        point += segmentKind.pointCount
    }
}
