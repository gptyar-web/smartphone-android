package com.telefonhooshmand.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class RoomApiExceptionTest {
    @Test public void definitiveRoomErrorsEndSession() {
        assertTrue(new RoomApiException(410,"room_closed").isTerminalRoomError());
        assertTrue(new RoomApiException(410,"room_expired").isTerminalRoomError());
        assertTrue(new RoomApiException(403,"invalid_room_credentials").isTerminalRoomError());
    }
    @Test public void transientOrUnexpectedErrorsDoNotEndSession() {
        assertFalse(new RoomApiException(500,"room_closed").isTerminalRoomError());
        assertFalse(new RoomApiException(429,"too_many_attempts").isTerminalRoomError());
        assertFalse(new RoomApiException(404,"gateway_error").isTerminalRoomError());
        assertFalse(new RoomApiException(404,"room_not_found").isTerminalRoomError());
        assertFalse(new RoomApiException(410,null).isTerminalRoomError());
        assertFalse(new RoomApiException(302,"room_closed").isTerminalRoomError());
        assertFalse(new RoomApiException(401,"invalid_client_key").isTerminalRoomError());
    }
    @Test public void rawServerTextIsNotExposed() {
        assertEquals("HTTP 500",new RoomApiException(500,"<script>alert(1)</script>").getMessage());
        assertEquals("HTTP 500",new RoomApiException(500,null).getMessage());
        assertEquals("room_full",new RoomApiException(409,"room_full").getMessage());
    }
}
