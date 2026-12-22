package audio.tembra.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Two direct `ByteBuffer`s laid out as the C structs of ABI revision 13 (contracts/engine-c-abi-v13.md), kept by the
 * engine and grown when a call needs more, so that a curve or a whole table crosses JNI in one call, as
 * [ArrangementBuffer] does for the arrangement. [curves] holds `tembra_automation_curve` records of 32 bytes
 * (`uint32 target`, `kind`, `effect`, `param`, `law`, `float low`, `high`, `uint32 point_count`); [points] holds
 * `tembra_automation_point` records of 24 bytes (`double beats`, `float value`, `travel`, `bend_x`, `bend_y`), the
 * curves' points one after another in the order of the curves. The engine's own `static_assert`s hold the structs to
 * these figures.
 *
 * One thread at a time: a fill and the call that reads it are the session's, on its main thread.
 */
internal class AutomationBuffer {
    var curves: ByteBuffer = direct(INITIAL_CURVES * CURVE_SIZE)
        private set

    var points: ByteBuffer = direct(INITIAL_POINTS * POINT_SIZE)
        private set

    /** Writes [curve] as the first record of [curves] and its points from the start of [points]. */
    fun fill(curve: EngineCurve) {
        reserve(1, curve.points.count)
        putCurve(0, curve)
        putPoints(0, curve.points)
    }

    /** Writes every curve of [table] with its points; returns how many points were written. */
    fun fill(table: List<EngineCurve>): Int {
        var total = 0
        for (curve in table) total += curve.points.count
        reserve(table.size, total)
        var written = 0
        table.forEachIndexed { index, curve ->
            putCurve(index, curve)
            putPoints(written, curve.points)
            written += curve.points.count
        }
        return total
    }

    private fun putCurve(index: Int, curve: EngineCurve) {
        val at = index * CURVE_SIZE
        curves.putInt(at, curve.target)
        curves.putInt(at + KIND_OFFSET, curve.kind.ordinal)
        curves.putInt(at + EFFECT_OFFSET, curve.effect)
        curves.putInt(at + PARAM_OFFSET, curve.param)
        curves.putInt(at + LAW_OFFSET, curve.law.ordinal)
        curves.putFloat(at + LOW_OFFSET, curve.low)
        curves.putFloat(at + HIGH_OFFSET, curve.high)
        curves.putInt(at + POINT_COUNT_OFFSET, curve.points.count)
    }

    private fun putPoints(first: Int, from: EnginePoints) {
        for (index in 0 until from.count) {
            val at = (first + index) * POINT_SIZE
            points.putDouble(at, from.beats[index])
            points.putFloat(at + VALUE_OFFSET, from.values[index])
            points.putFloat(at + TRAVEL_OFFSET, from.travels[index])
            points.putFloat(at + BEND_X_OFFSET, from.bendX[index])
            points.putFloat(at + BEND_Y_OFFSET, from.bendY[index])
        }
    }

    /** Room for [curveCount] curves and [pointCount] points; a buffer that is too small is replaced by one at least twice its size. */
    private fun reserve(curveCount: Int, pointCount: Int) {
        if (curveCount * CURVE_SIZE > curves.capacity()) curves = direct(maxOf(curveCount * CURVE_SIZE, curves.capacity() * 2))
        if (pointCount * POINT_SIZE > points.capacity()) points = direct(maxOf(pointCount * POINT_SIZE, points.capacity() * 2))
    }

    private fun direct(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

    companion object {
        const val CURVE_SIZE = 32
        const val KIND_OFFSET = 4
        const val EFFECT_OFFSET = 8
        const val PARAM_OFFSET = 12
        const val LAW_OFFSET = 16
        const val LOW_OFFSET = 20
        const val HIGH_OFFSET = 24
        const val POINT_COUNT_OFFSET = 28

        const val POINT_SIZE = 24
        const val VALUE_OFFSET = 8
        const val TRAVEL_OFFSET = 12
        const val BEND_X_OFFSET = 16
        const val BEND_Y_OFFSET = 20

        /** Room that a project with a few curves never outgrows; a larger one grows the buffers once. */
        const val INITIAL_CURVES = 64
        const val INITIAL_POINTS = 1024
    }
}
