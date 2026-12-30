package com.college.controllers;

import com.college.responses.ErrorResponse;
import com.college.services.ActionRejectedException;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.io.IOException;

@RestControllerAdvice
public class RejectionHandler {

    @ExceptionHandler(ActionRejectedException.class)
    public ResponseEntity<ErrorResponse> rejected(ActionRejectedException e) {
        HttpStatus status = e.errorCode() == ErrorResponse.NOT_FOUND ? HttpStatus.NOT_FOUND : HttpStatus.CONFLICT;
        return ResponseEntity.status(status).body(new ErrorResponse(e.errorCode(), e.getMessage()));
    }

    /** צופה שסגר את הדף מנתק את החיבור החי. זה מצב רגיל, ולכן לא רושמים אותו כשגיאה. */
    @ExceptionHandler(IOException.class)
    public void viewerLeft(IOException e, HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (request.getDispatcherType() != DispatcherType.ASYNC) {
            throw e;
        }
    }
}
