package com.owoke.scheduler.commute;

/** Оценка дороги: measured показывает, основана ли она на записанных поездках. */
public record TravelEstimate(int minutes, int tripCount, boolean measured) {
}
