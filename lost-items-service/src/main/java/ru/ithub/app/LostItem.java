package ru.ithub.app;

public record LostItem(long id, long applicantId, String item, String place, int daysAgo, boolean found) {

}
