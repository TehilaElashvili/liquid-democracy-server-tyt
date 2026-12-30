package com.college.responses;

import com.college.models.AppUser;

import java.util.List;

public class MembersResponse extends BasicResponse {
    private final List<AppUser> members;
    private final AppUser generalDelegate;

    public MembersResponse(List<AppUser> members, AppUser generalDelegate) {
        super(true, null);
        this.members = members;
        this.generalDelegate = generalDelegate;
    }

    public List<AppUser> getMembers() {
        return members;
    }

    public AppUser getGeneralDelegate() {
        return generalDelegate;
    }
}
