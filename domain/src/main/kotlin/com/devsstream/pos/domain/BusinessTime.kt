package com.devsstream.pos.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The shop's time zone. Business days and happy hours are read in this zone, never the phone's zone. */
val SHOP_ZONE: ZoneId = ZoneId.of("Asia/Dhaka")

fun Instant.businessDay(): LocalDate = atZone(SHOP_ZONE).toLocalDate()

fun Instant.shopTime(): LocalTime = atZone(SHOP_ZONE).toLocalTime()
