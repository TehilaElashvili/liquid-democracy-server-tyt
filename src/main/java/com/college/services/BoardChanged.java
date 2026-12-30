package com.college.services;

/** נשלח כשהלוח של הצעה השתנה. הצופים מקבלים עדכון רק אחרי שהשינוי נשמר במסד. */
public record BoardChanged(long proposalId) {
}
