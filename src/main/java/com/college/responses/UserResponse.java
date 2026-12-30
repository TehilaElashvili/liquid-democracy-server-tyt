package com.college.responses;

import com.college.models.AppUser;

public class UserResponse extends BasicResponse {
    private final AppUser user;

    public UserResponse(AppUser user) {
        super(true, null);
        this.user = user;
    }

    public AppUser getUser() {
        return user;
    }
}
