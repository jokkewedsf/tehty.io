package com.erp.backend.services;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.JobMaterial;
import com.erp.backend.entities.Material;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.JobMaterialRepository;
import com.erp.backend.repositories.MaterialRepository;

/**
 * Materials added in the field (as in Jobi: Hyväksytty / Hyväksymätön). A field worker's new material can
 * be used on jobs at once but waits for the office, which checks the name and prices and approves it, or
 * merges it into an existing material so the price list doesn't fill up with duplicates.
 */
@Service
public class MaterialApprovals {

    private final MaterialRepository materials;
    private final JobMaterialRepository jobMaterials;
    private final AuditService audit;

    public MaterialApprovals(MaterialRepository materials, JobMaterialRepository jobMaterials, AuditService audit) {
        this.materials = materials;
        this.jobMaterials = jobMaterials;
        this.audit = audit;
    }

    /** A new material: approved when the office adds it, waiting when a field worker does. */
    @Transactional
    public Material markNew(User user, Material material) {
        material.setApproved(user.getRole().actsForOthers());
        material.setCreatedByName((user.getFirstName() + " " + user.getLastName()).strip());
        return materials.save(material);
    }

    /** Field workers may change only their own materials that are still waiting. */
    public void checkEdit(User user, Material material) {
        if (user.getRole().actsForOthers()) return;
        if (material.isApproved()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Hyväksyttyä materiaalia muuttaa toimisto.");
    }

    @Transactional
    public Material approve(User user, long materialId) {
        requireOffice(user);
        Material material = own(user, materialId);
        material.setApproved(true);
        audit.record("material.approve", "Material", materialId, material.getName());
        return materials.save(material);
    }

    /** Moves the material's job rows to the target material and deletes the duplicate. */
    @Transactional
    public Material merge(User user, long materialId, long intoId) {
        requireOffice(user);
        if (materialId == intoId) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valitse toinen materiaali.");
        Material duplicate = own(user, materialId);
        Material target = own(user, intoId);
        int moved = 0;
        for (JobMaterial row : jobMaterials.findByMaterialId(duplicate.getId())) {
            if (row.getTenant() == null || !row.getTenant().getId().equals(user.getTenant().getId())) continue;
            row.setMaterial(target);
            jobMaterials.save(row);
            moved++;
        }
        materials.delete(duplicate);
        audit.record("material.merge", "Material", intoId, duplicate.getName() + " → " + target.getName() + " (" + moved + " riviä)");
        return target;
    }

    private Material own(User user, long id) {
        return materials.findById(id).filter((m) -> m.getTenant() != null && m.getTenant().getId().equals(user.getTenant().getId()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Materiaalia ei löydy."));
    }

    private static void requireOffice(User user) {
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Materiaalit hyväksyy toimisto.");
    }
}
