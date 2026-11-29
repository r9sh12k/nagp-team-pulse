package com.teampulse.identity.domain.org;

import com.teampulse.security.NodeType;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.Table;

/** A (client) account (level 3), e.g. "Contoso". */
@Entity
@Table(name = "account")
@DiscriminatorValue("ACCOUNT")
@PrimaryKeyJoinColumn(name = "id")
public class Account extends OrgNode {

    @Column(name = "client_name", length = 200)
    private String clientName;

    protected Account() {
        // for JPA
    }

    public Account(OrgNode businessUnit, String code, String name, String clientName) {
        super(businessUnit, code, name, NodeType.ACCOUNT);
        this.clientName = clientName;
    }

    @Override
    public NodeType nodeType() {
        return NodeType.ACCOUNT;
    }

    public void changeClientName(String newClientName) {
        this.clientName = newClientName;
    }

    public String getClientName() {
        return clientName;
    }
}
