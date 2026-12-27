package work.okamyuji.koenote.core

const val SAMPLE_RATE = 16_000

fun secondsOf(samples: Long): Long = samples / SAMPLE_RATE

fun formatDuration(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    return buildString {
        if (hours > 0) append("${hours}時間")
        if (seconds >= 60) append("${minutes}分")
        append("${seconds % 60}秒")
    }
}
