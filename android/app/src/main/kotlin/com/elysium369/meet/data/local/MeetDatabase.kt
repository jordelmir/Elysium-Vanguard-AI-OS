package com.elysium369.meet.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.elysium369.meet.data.local.dao.*
import com.elysium369.meet.data.local.entities.*
import com.elysium369.meet.ride.data.local.RideCommandOutboxDao
import com.elysium369.meet.ride.data.local.RideCommandOutboxEntity
import com.elysium369.meet.safety.data.local.SafetyCommandOutboxDao
import com.elysium369.meet.safety.data.local.SafetyCommandOutboxEntity
import com.elysium369.meet.safety.data.local.SafetyLocalPayloadEntity
import com.elysium369.meet.safety.data.local.SafetyPayloadDao
import com.elysium369.meet.safety.data.local.SafetyPublicClaimEntity
import com.elysium369.meet.safety.data.local.SafetyPublicCaseEntity
import com.elysium369.meet.safety.evidence.SafetyEvidenceEntity
import com.elysium369.meet.safety.evidence.SafetyEvidenceDao
import com.elysium369.meet.safety.data.local.SafetyPublicDao
import com.elysium369.meet.safety.data.local.SafetyPublicPointEntity
import com.elysium369.meet.safety.data.local.SafetyPublicTimelineEntity
import com.elysium369.meet.safety.data.local.SafetyReportDao
import com.elysium369.meet.safety.data.local.SafetyReportEntity
import com.elysium369.meet.vehiclelife.costs.local.VehicleFinancialLedgerDao
import com.elysium369.meet.vehiclelife.costs.local.VehicleFinancialLedgerEntity
import com.elysium369.meet.core.emissions.storage.*
import com.elysium369.meet.commerce.data.local.CommerceOrderEntity
import com.elysium369.meet.commerce.data.local.CommerceOrderDao
import com.elysium369.meet.core.operations.data.OperationCaseEntity
import com.elysium369.meet.core.operations.data.CorrelatedIncidentEntity
import com.elysium369.meet.core.operations.data.OperationCaseDao
import com.elysium369.meet.core.operations.data.CorrelatedIncidentDao
import com.elysium369.meet.safety.science.data.*

@Database(
    entities = [
        VehicleEntity::class,
        ActiveVehicleSelectionEntity::class,
        LegalCaseEntity::class,
        LegalJournalEventEntity::class,
        LegalEvidenceItemEntity::class,
        LegalCustodyEventEntity::class,
        LegalReminderEntity::class,
        LegalExpenseEntity::class,
        FuelTransactionEntity::class,
        FuelRewardLedgerEntryEntity::class,
        FuelStationPriceObservationEntity::class,
        DiagnosticSessionEntity::class,
        DtcEventEntity::class,
        TripEntity::class,
        AdapterProfileEntity::class,
        DtcDefinitionEntity::class,
        MaintenanceAlertEntity::class,
        AiConsultEntity::class,
        CustomPidEntity::class,
        DashboardEntity::class,
        DashboardWidgetEntity::class,
        SensorHistoryEntity::class,
        HealthSnapshotEntity::class,
        MaintenanceLogEntity::class,
        RepairHistoryEntity::class,
        BusinessProfileEntity::class,
        FleetEntity::class,
        FleetMemberEntity::class,
        ChatMessageEntity::class,
        ChatBlocklistEntity::class,
        ChatReportEntity::class,
        DvirReportEntity::class,
        VehicleDnaProfileEntity::class,
        RepairCaseEntity::class,
        PredictionEventEntity::class,

        // FEATURE ENTITIES
        LiveSessionEntity::class,
        LiveSnapshotEntity::class,
        MechanicNoteEntity::class,
        RepairPhotoEntity::class,
        RepairPartEntity::class,
        RepairVoteEntity::class,
        RepairCommentEntity::class,
        RepairVerificationEntity::class,
        ServiceRequestEntity::class,
        ServiceBidEntity::class,
        PartsStoreEntity::class,
        PartRequestEntity::class,
        PartOfferEntity::class,
        EvidencePackageEntity::class,
        VehicleTwinProfileEntity::class,
        TwinAnomalyEntity::class,
        TowTruckRequestEntity::class,
        TowJobEntity::class,
        RatingEntity::class,
        ProviderProfileEntity::class,

        // KNOWLEDGE GRAPH ENTITIES
        DtcSymptomEntity::class,
        DtcCauseEntity::class,
        DtcProcedureEntity::class,
        DtcRelatedPidEntity::class,
        DtcCoOccurrenceEntity::class,
        DtcVehicleCompatEntity::class,
        DtcVerifiedFixEntity::class,
        DtcRepairCostEntity::class,
        DtcSearchIndexEntity::class,

        // ELYSIUM VANGUARD KNOWLEDGE ENGINE v4.0
        MeetKnowledgeMatrixEntity::class,
        MechanicalProcedureEntity::class,
        ComponentRebuildGuideEntity::class,
        SymptomGuideEntity::class,
        TrenchKnowledgeEntity::class,
        AutomotiveChemicalEntity::class,
        ToolUsageGuideEntity::class,
        SafetyProtocolEntity::class,

        // GAUGE MARKETPLACE ENTITIES
        SavedGaugeEntity::class,
        GaugeListingCacheEntity::class,

        // MEET RIDES
        RideRequestEntity::class,
        ActiveRideSelectionEntity::class,
        RideOfferEntity::class,
        RideChatMessageEntity::class,
        RideCommandOutboxEntity::class,

        // ELYSIUM COMMUNICATIONS CORE
        CommunicationConversationEntity::class,
        CommunicationParticipantEntity::class,
        CommunicationEventEntity::class,
        CommunicationReceiptEntity::class,
        CommunicationCallEntity::class,
        CommunicationIdentityProfileEntity::class,
        CommunicationPrivacySettingsEntity::class,
        CommunicationRelationshipEntity::class,
        CommunicationLocalBlockEntity::class,
        CommunicationPresenceLeaseEntity::class,
        CommunicationMeshPeerEntity::class,
        CommunicationMeshOutboxEntity::class,

        // IDENTITY VERIFICATION
        DriverVerificationEntity::class,
        PassengerVerificationEntity::class,

        // ELYSIUM VANGUARD TELEMETRY INTELLIGENCE
        VanguardObdSessionEntity::class,
        ObdPidSampleEntity::class,
        ObdCommandLogEntity::class,
        EcuFailureEventEntity::class,
        CompatibilityRuleEntity::class,
        VehicleProfileSnapshotEntity::class,
        Mode06ResultEntity::class,
        FreezeFrameEntity::class,
        DerivedMetricEntity::class,
        HealthScoreEntity::class,
        RepairRecommendationEntity::class,
        AiDiagnosticResultEntity::class,
        VehicleHistoryEntity::class,
        PdfReportEntity::class,
        AuditLogEntity::class,
        FixRolloutEntity::class,

        // ELYSIUM VANGUARD COMMERCE TRUST CORE
        VanguardEventEntity::class,
        MarketplaceLedgerEntryEntity::class,
        VanguardOutboxEntity::class,

        // CERTIFIED REPORTS V2 (see docs/reports/V2-CERTIFIED-PDF-AND-HISTORY.md)
        CertifiedReportEntity::class,
        ReportEvidenceEntity::class,
        RepairActionEntity::class,
        ReportSignatureEntity::class,
        DiagnosticSnapshotEntity::class,
        DiagnosticFindingEntity::class,
        DiagnosticExchangeEntity::class,
        EncryptedEvidenceBlobEntity::class,
        DiagnosticObservationEntity::class,
        FindingDiagnosticSnapshotEntity::class,
        FindingSnapshotExchangeRefEntity::class,
        DiagnosticSessionIntegrityEntity::class,

        // VEHICLE ACCESS & IMMO
        com.elysium369.meet.data.local.entities.VehicleAccessCredentialEntity::class,
        com.elysium369.meet.data.local.entities.AccessGrantEntity::class,
        com.elysium369.meet.data.local.entities.AccessAuditEventEntity::class,

        // HUMAN CAPABILITY PLATFORM & EVIDENCE LEDGER
        HumanityProgressEntity::class,
        HumanityEvidenceEntity::class,
        HumanityCapabilityEntity::class,

        // ELYSIUM VANGUARD MARKET OPERATING SYSTEM PROJECTIONS
        MarketOrganizationProjectionEntity::class,
        LegalMatterProjectionEntity::class,
        PropertyListingProjectionEntity::class,
        FuelCouponProjectionEntity::class,
        MarketCommandOutboxEntity::class,

        // VANGUARD CONVERGENCE V5 EVIDENCE + PRIVACY-FILTERED OFFLINE SPOOL
        VehicleIdentityObservationEntity::class,
        DiagnosticScanManifestEntity::class,
        TelemetryUploadQueueEntity::class,

        // ACTIVE OPERATIONS REGISTRY
        com.elysium369.meet.core.operations.ActiveOperationEntity::class,

        // MOBILITY PERSISTENCE (SafeJourney, PttChannel, ScheduledRide)
        SafeJourneyEntity::class,
        PttChannelEntity::class,
        PttChannelMemberEntity::class,
        ScheduledRideEntity::class,
        FavoriteRouteEntity::class,

        // SAFETY FOUNDATION V1
        SafetyLocalPayloadEntity::class,
        SafetyReportEntity::class,
        SafetyCommandOutboxEntity::class,

        // SAFETY FOUNDATION V2 — PUBLIC PROJECTIONS
        SafetyEvidenceEntity::class,
        SafetyPublicPointEntity::class,
        SafetyPublicCaseEntity::class,
        SafetyPublicTimelineEntity::class,
        SafetyPublicClaimEntity::class,
        com.elysium369.meet.safety.data.local.SafetyReportUpdateEntity::class,
        VehicleFinancialLedgerEntity::class,
        // EMISSIONS LAB PERSISTENCE
        EmissionSessionEntity::class,
        EmissionFrameEntity::class,
        EmissionPhaseResultEntity::class,
        EmissionEstimateEntity::class,
        GasProbeCalibrationEntity::class,
        // LOCAL COMMERCE & DELIVERY (PULPERIAS & SODAS)
        CommerceOrderEntity::class,
        // EAOS — AUTONOMOUS OPERATIONS ENGINE PERSISTENCE (ASCENSION §23-25)
        OperationCaseEntity::class,
        CorrelatedIncidentEntity::class,

        // ELYSIUM SAFETY SCIENTIFIC CORE v1 (P0-P3)
        SciEntityEntity::class,
        SciEntityRelationEntity::class,
        SciClaimEntity::class,
        SciClaimEvidenceEntity::class,
        SciClaimRelationEntity::class,
        SciEventEntity::class,
        SciKnowledgeEventEntity::class,
        SciAuthorityAssertionEntity::class,
        SciDutyAssertionEntity::class,
        SciAccountabilityActionEntity::class,
        SciHypothesisEntity::class,
        SciProvenanceNodeEntity::class,
        SciProvenanceEdgeEntity::class,
        SciResearchDatasetEntity::class,
        SciResearchRunEntity::class,
        SciReplicationEntity::class,
        SciPublicationEntity::class,
        SciStateTransitionEntity::class,
        SciCheckpointEntity::class,
        // v90 — Authority infrastructure
        ScientificCommandEntity::class,
        SciEvidenceReferenceEntity::class,
        SciTemporalIntegrityEntity::class,
        SciSourceLineageEntity::class,
        SciCaseEntity::class,
        SciCaseItemEntity::class,
    ],
    version = 92,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class MeetDatabase : RoomDatabase() {
    abstract fun vehicleDao(): VehicleDao
    abstract fun activeVehicleSelectionDao(): ActiveVehicleSelectionDao
    abstract fun legalEvidenceDao(): LegalEvidenceDao
    abstract fun fuelLedgerDao(): FuelLedgerDao
    abstract fun sessionDao(): DiagnosticSessionDao
    abstract fun dtcDao(): DtcDao
    abstract fun tripDao(): TripDao
    abstract fun adapterDao(): AdapterProfileDao
    abstract fun dtcDefinitionDao(): DtcDefinitionDao
    abstract fun maintenanceDao(): MaintenanceAlertDao
    abstract fun aiConsultDao(): AiConsultDao
    abstract fun customPidDao(): CustomPidDao
    abstract fun dashboardDao(): DashboardDao
    abstract fun sensorHistoryDao(): SensorHistoryDao
    abstract fun healthSnapshotDao(): HealthSnapshotDao
    abstract fun maintenanceLogDao(): MaintenanceLogDao
    abstract fun repairHistoryDao(): RepairHistoryDao
    abstract fun fleetDao(): FleetDao
    abstract fun chatDao(): ChatDao
    abstract fun chatReportDao(): ChatReportDao
    abstract fun dvirReportDao(): DvirReportDao
    abstract fun vehicleDnaDao(): VehicleDnaDao
    abstract fun repairCaseDao(): RepairCaseDao
    abstract fun predictionEventDao(): PredictionEventDao

    // NEW FEATURE DAOS
    abstract fun liveSessionDao(): LiveSessionDao
    abstract fun repairNetworkAddonsDao(): RepairNetworkAddonsDao
    abstract fun marketplaceDao(): MarketplaceDao
    abstract fun blackBoxDao(): BlackBoxDao
    abstract fun vehicleTwinDao(): VehicleTwinDao
    abstract fun towTruckDao(): TowTruckDao
    abstract fun towJobDao(): TowJobDao
    abstract fun ratingDao(): RatingDao
    abstract fun providerProfileDao(): ProviderProfileDao

    // KNOWLEDGE GRAPH DAO
    abstract fun dtcKnowledgeGraphDao(): DtcKnowledgeGraphDao
    abstract fun mechanicalKnowledgeDao(): MechanicalKnowledgeDao

    // GAUGE MARKETPLACE DAO
    abstract fun savedGaugeDao(): SavedGaugeDao

    // MEET RIDES DAO
    abstract fun rideDao(): RideDao
    abstract fun rideCommandOutboxDao(): RideCommandOutboxDao

    // ELYSIUM COMMUNICATIONS CORE DAO
    abstract fun communicationDao(): CommunicationDao

    // ELYSIUM VANGUARD TELEMETRY DAO
    abstract fun vanguardTelemetryDao(): VanguardTelemetryDao

    // ELYSIUM VANGUARD COMMERCE DAO
    abstract fun vanguardCommerceDao(): VanguardCommerceDao

    // CERTIFIED REPORTS V2 DAOs (see docs/reports/V2-CERTIFIED-PDF-AND-HISTORY.md)
    abstract fun certifiedReportDao(): CertifiedReportDao
    abstract fun reportEvidenceDao(): ReportEvidenceDao
    abstract fun repairActionDao(): RepairActionDao
    abstract fun reportSignatureDao(): ReportSignatureDao
    abstract fun diagnosticSnapshotDao(): DiagnosticSnapshotDao
    abstract fun diagnosticEvidenceDao(): DiagnosticEvidenceDao
    abstract fun diagnosticFindingDao(): DiagnosticFindingDao

    // VEHICLE ACCESS & IMMO DAO
    abstract fun vehicleAccessDao(): com.elysium369.meet.data.local.dao.VehicleAccessDao

    // HUMAN CAPABILITY PLATFORM DAOs
    abstract fun humanityProgressDao(): HumanityProgressDao
    abstract fun humanityEvidenceDao(): HumanityEvidenceDao
    abstract fun humanityCapabilityDao(): HumanityCapabilityDao

// ELYSIUM VANGUARD MARKET OPERATING SYSTEM
        abstract fun marketOsDao(): MarketOsDao
        abstract fun vanguardConvergenceDao(): VanguardConvergenceDao

        // ACTIVE OPERATIONS REGISTRY
        abstract fun activeOperationDao(): ActiveOperationDao

        // MOBILITY DAOs
        abstract fun safeJourneyDao(): SafeJourneyDao
        abstract fun pttChannelDao(): PttChannelDao
        abstract fun scheduledRideDao(): ScheduledRideDao

        // SAFETY FOUNDATION V1 DAOs
        abstract fun safetyPayloadDao(): SafetyPayloadDao
        abstract fun safetyReportDao(): SafetyReportDao
        abstract fun safetyCommandOutboxDao(): SafetyCommandOutboxDao

        // SAFETY FOUNDATION V2 — PUBLIC PROJECTIONS DAO
        abstract fun safetyPublicDao(): SafetyPublicDao
        abstract fun safetyEvidenceDao(): SafetyEvidenceDao

        // VEHICLE FINANCIAL LEDGER DAO
        abstract fun vehicleFinancialLedgerDao(): VehicleFinancialLedgerDao

        // EMISSIONS LAB DAO
        abstract fun emissionDao(): EmissionDao

        // LOCAL COMMERCE & DELIVERY DAO
        abstract fun commerceOrderDao(): CommerceOrderDao

        // EAOS — AUTONOMOUS OPERATIONS ENGINE DAOs (ASCENSION §23-25)
        abstract fun operationCaseDao(): OperationCaseDao
        abstract fun correlatedIncidentDao(): CorrelatedIncidentDao

        // ELYSIUM SAFETY SCIENTIFIC CORE v1 DAO
        abstract fun safetyScienceDao(): SafetyScienceDao

        // ELYSIUM SAFETY SCIENTIFIC AUTHORITY v1 DAO
        abstract fun scientificAuthorityDao(): ScientificAuthorityDao

        // SAFETY REPORT CONTINUOUS UPDATES DAO
        abstract fun safetyReportUpdateDao(): com.elysium369.meet.safety.data.local.SafetyReportUpdateDao
}
