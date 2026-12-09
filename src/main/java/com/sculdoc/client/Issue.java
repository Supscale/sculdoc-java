package com.sculdoc.client;

/**
 * One validation issue of an error.
 *
 * @param path JSON path of the value, e.g. {@code $.customer.name}
 * @param message what is wrong there (English)
 */
public record Issue(String path, String message) {}
