package com.erp.backend.services;

import com.erp.backend.entities.Project;

import java.util.List;

/** Job numbers per company: TY-1001, TY-1002…, continuing from the highest number already used. */
public final class ProjectNumbers {

    private ProjectNumbers() {
    }

    public static String next(List<Project> existing) {
        long highest = existing.stream()
            .map(Project::getCode)
            .filter(code -> code != null && code.startsWith("TY-"))
            .map(code -> code.substring(3).replaceAll("\\D", ""))
            .filter(digits -> !digits.isEmpty() && digits.length() < 10)
            .mapToLong(Long::parseLong)
            .max()
            .orElse(1000L);
        return "TY-" + (highest + 1);
    }
}
