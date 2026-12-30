package com.college.models;

/**
 * איך נספר הקול של חבר אחד בהצעה אחת.
 * choice ריק כשהקול לא נספר. resolvedBy הוא מי שהצביע בפועל, או מי שהשרשרת נעצרה אצלו.
 */
public record Resolution(Choice choice, Source source, Long resolvedBy) {

    public enum Source {
        DIRECT, DELEGATED, NONE
    }
}
