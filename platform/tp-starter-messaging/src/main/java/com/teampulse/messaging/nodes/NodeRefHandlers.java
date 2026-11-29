package com.teampulse.messaging.nodes;

import com.teampulse.events.EventEnvelope;
import com.teampulse.events.EventTypes;
import com.teampulse.events.IdentityEvents.OrgNodeArchived;
import com.teampulse.events.IdentityEvents.OrgNodeCreated;
import com.teampulse.events.IdentityEvents.OrgNodeMoved;
import com.teampulse.events.IdentityEvents.OrgNodeUpdated;
import com.teampulse.messaging.consume.EventHandler;

/**
 * Event handlers that keep {@code node_ref} in sync with identity-service. Every handler is idempotent
 * (upserts / set-based updates), as required by at-least-once delivery.
 */
public final class NodeRefHandlers {

    private NodeRefHandlers() {
    }

    private static String v1(String eventName) {
        return EventTypes.detailType(eventName, 1);
    }

    public static final class Created implements EventHandler<OrgNodeCreated> {
        private final NodeRefStore store;

        public Created(NodeRefStore store) {
            this.store = store;
        }

        @Override public String detailType() { return v1(EventTypes.ORG_NODE_CREATED); }
        @Override public Class<OrgNodeCreated> payloadType() { return OrgNodeCreated.class; }

        @Override
        public void handle(EventEnvelope<OrgNodeCreated> event) {
            OrgNodeCreated d = event.data();
            store.upsert(event.orgId(), d.nodeId(), d.nodeType(), d.name(), d.path());
        }
    }

    public static final class Updated implements EventHandler<OrgNodeUpdated> {
        private final NodeRefStore store;

        public Updated(NodeRefStore store) {
            this.store = store;
        }

        @Override public String detailType() { return v1(EventTypes.ORG_NODE_UPDATED); }
        @Override public Class<OrgNodeUpdated> payloadType() { return OrgNodeUpdated.class; }

        @Override
        public void handle(EventEnvelope<OrgNodeUpdated> event) {
            OrgNodeUpdated d = event.data();
            store.update(event.orgId(), d.nodeId(), d.nodeType(), d.name(), d.path(), d.status());
        }
    }

    public static final class Moved implements EventHandler<OrgNodeMoved> {
        private final NodeRefStore store;

        public Moved(NodeRefStore store) {
            this.store = store;
        }

        @Override public String detailType() { return v1(EventTypes.ORG_NODE_MOVED); }
        @Override public Class<OrgNodeMoved> payloadType() { return OrgNodeMoved.class; }

        @Override
        public void handle(EventEnvelope<OrgNodeMoved> event) {
            store.rebase(event.orgId(), event.data().oldPath(), event.data().newPath());
        }
    }

    public static final class Archived implements EventHandler<OrgNodeArchived> {
        private final NodeRefStore store;

        public Archived(NodeRefStore store) {
            this.store = store;
        }

        @Override public String detailType() { return v1(EventTypes.ORG_NODE_ARCHIVED); }
        @Override public Class<OrgNodeArchived> payloadType() { return OrgNodeArchived.class; }

        @Override
        public void handle(EventEnvelope<OrgNodeArchived> event) {
            store.archive(event.orgId(), event.data().nodeId());
        }
    }
}
