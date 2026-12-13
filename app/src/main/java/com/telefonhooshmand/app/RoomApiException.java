package com.telefonhooshmand.app;

/** Stable server error codes; network and gateway errors must not masquerade as room closure. */
final class RoomApiException extends Exception {
    private final int status;
    RoomApiException(int status, String code) {
        super(code != null && code.matches("[a-zA-Z0-9_]{1,80}") ? code : "HTTP " + status);
        this.status = status;
    }

    boolean isTerminalRoomError() {
        String code = getMessage();
        return (status == 410 && ("room_closed".equals(code) || "room_expired".equals(code)))
            // Legacy servers can return room_not_found during a database outage.
            || (status == 403 && "invalid_room_credentials".equals(code));
    }
}
