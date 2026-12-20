package ru.ithub.app;

public record LostItemInput(long applicantId, String item, String place, int daysAgo, boolean found) {
}
