package org.adaway.ui.log

enum class LogEntrySort {
    TOP_LEVEL_DOMAIN {
        override fun comparator(): Comparator<LogEntry> = Comparator { a, b ->
            val partsA = a.host.split('.').reversed()
            val partsB = b.host.split('.').reversed()
            val minLen = minOf(partsA.size, partsB.size)
            for (i in 0 until minLen) {
                val cmp = partsA[i].compareTo(partsB[i])
                if (cmp != 0) return@Comparator cmp
            }
            partsA.size.compareTo(partsB.size)
        }
    },
    ALPHABETICAL {
        override fun comparator(): Comparator<LogEntry> = compareBy { it.host }
    };

    abstract fun comparator(): Comparator<LogEntry>
}
