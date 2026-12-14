package com.dynastywindow.provider;

/** The upstream source answered, and the requested user, league or resource doesn't exist. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
