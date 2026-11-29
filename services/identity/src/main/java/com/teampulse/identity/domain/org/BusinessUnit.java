package com.teampulse.identity.domain.org;

import com.teampulse.security.NodeType;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.Table;

/** A business unit (level 2), e.g. "Digital Engineering". */
@Entity
@Table(name = "business_unit")
@DiscriminatorValue("BU")
@PrimaryKeyJoinColumn(name = "id")
public class BusinessUnit extends OrgNode {

    @Column(name = "cost_centre", length = 40)
    private String costCentre;

    protected BusinessUnit() {
        // for JPA
    }

    public BusinessUnit(OrgNode organization, String code, String name, String costCentre) {
        super(organization, code, name, NodeType.BU);
        this.costCentre = costCentre;
    }

    @Override
    public NodeType nodeType() {
        return NodeType.BU;
    }

    public void changeCostCentre(String newCostCentre) {
        this.costCentre = newCostCentre;
    }

    public String getCostCentre() {
        return costCentre;
    }
}
