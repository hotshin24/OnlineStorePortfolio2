package com.shop.admin;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.assertThat;

class C42026LookupPlanTest {
    private String migration(String name) throws Exception {
        Path root = Files.isDirectory(Path.of("db/migration")) ? Path.of("db/migration") : Path.of("../db/migration");
        return Files.readString(root.resolve(name));
    }
    @Test void memberEventsAndSnapshotsHaveCoveringLookupPaths() throws Exception {
        assertThat(migration("V353__stat_member_lookup_indexes.sql")).contains(
            "(TEST_ACCOUNT_YN, MEMBER_STATUS_CD, GRADE_ID)", "(MEMBER_ID, JOIN_CHANNEL_CD)",
            "(WITHDRAWN_AT, TEST_ACCOUNT_YN)", "(DORMANT_CONVERTED_AT, TEST_ACCOUNT_YN)",
            "(DORMANT_RELEASED_AT, TEST_ACCOUNT_YN)");
    }
    @Test void previousBuyerLookupCoversBothExistingTimePredicates() throws Exception {
        assertThat(migration("V354__stat_buyer_lookup_index.sql"))
            .contains("(MEMBER_ID, PAYMENT_COMPLETED_AT, ORDERED_AT)");
    }
    @Test void consentLookupHasCurrentRangeAndBoundaryPaths() throws Exception {
        assertThat(migration("V355__stat_consent_lookup_indexes.sql")).contains(
            "(CURRENT_YN, CONSENT_ITEM_CD, CONSENT_CHANGED_AT, MEMBER_ID, AGREED_YN)",
            "(CONSENT_ITEM_CD, CONSENT_CHANGED_AT, MEMBER_ID)",
            "IX_MBR_CONSENT_MEMBER_ITEM_CHANGED");
    }
}
