package com.college.models;

/** משתמש כפי שמותר להעביר בין חלקי השרת. גיבוב הסיסמה לא נכלל כאן בכוונה. */
public record AppUser(long id, String username, String displayName, String scope) {
}
