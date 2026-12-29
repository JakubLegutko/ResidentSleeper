package com.residentsleeper.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DurationFormatUtilsTest {

    @Test
    fun formatMinutes_inMinutesMode_returnsFormattedMinutesWithSuffix() {
        assertThat(DurationFormatUtils.formatMinutes(0, false)).isEqualTo("0 min")
        assertThat(DurationFormatUtils.formatMinutes(45, false)).isEqualTo("45 min")
        assertThat(DurationFormatUtils.formatMinutes(75, false)).isEqualTo("75 min")
        assertThat(DurationFormatUtils.formatMinutes(150, false)).isEqualTo("150 min")
        assertThat(DurationFormatUtils.formatMinutes(45, false, "m")).isEqualTo("45 m")
    }

    @Test
    fun formatMinutes_inHhMmMode_returnsPaddedHoursAndMinutes() {
        assertThat(DurationFormatUtils.formatMinutes(0, true)).isEqualTo("00:00")
        assertThat(DurationFormatUtils.formatMinutes(5, true)).isEqualTo("00:05")
        assertThat(DurationFormatUtils.formatMinutes(45, true)).isEqualTo("00:45")
        assertThat(DurationFormatUtils.formatMinutes(60, true)).isEqualTo("01:00")
        assertThat(DurationFormatUtils.formatMinutes(75, true)).isEqualTo("01:15")
        assertThat(DurationFormatUtils.formatMinutes(150, true)).isEqualTo("02:30")
        assertThat(DurationFormatUtils.formatMinutes(360, true)).isEqualTo("06:00")
    }

    @Test
    fun formatShort_inMinutesMode_returnsNumberWithM() {
        assertThat(DurationFormatUtils.formatShort(0, false)).isEqualTo("0m")
        assertThat(DurationFormatUtils.formatShort(15, false)).isEqualTo("15m")
        assertThat(DurationFormatUtils.formatShort(75, false)).isEqualTo("75m")
    }

    @Test
    fun formatShort_inHhMmMode_returnsHhMmString() {
        assertThat(DurationFormatUtils.formatShort(0, true)).isEqualTo("00:00")
        assertThat(DurationFormatUtils.formatShort(8, true)).isEqualTo("00:08")
        assertThat(DurationFormatUtils.formatShort(45, true)).isEqualTo("00:45")
        assertThat(DurationFormatUtils.formatShort(75, true)).isEqualTo("01:15")
        assertThat(DurationFormatUtils.formatShort(135, true)).isEqualTo("02:15")
    }
}
