package com.erp.backend.enums;

/**
 * A user's role within their company. Owner includes office, office includes technician
 * (see SecurityConfig#roleHierarchy). Read-only sees what the office sees but cannot change anything.
 */
public enum Role {
    /** Runs the company account: users, company details, plan and integrations, plus all office work. */
    OWNER,
    /** Quotes, jobs, invoicing, purchases, reports and approving hours. */
    OFFICE,
    /** Field work: own day, hours, materials, checklists and photos. */
    TECHNICIAN,
    /** Can view office data, for example an accountant or a manager; every change is refused. */
    READ_ONLY;

    /** Sees everyone's data in the company, as the office does. */
    public boolean seesOfficeData() {
        return this != TECHNICIAN;
    }

    /** May record or change things on behalf of other people. */
    public boolean actsForOthers() {
        return this == OWNER || this == OFFICE;
    }
}
