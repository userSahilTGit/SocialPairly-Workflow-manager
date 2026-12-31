package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.constants.IdentityReferenceEnums;
import com.SocialPairly_Workflow_Manager.constants.OnboardingSteps;
import com.SocialPairly_Workflow_Manager.dto.AdminIdentityDocumentItemDto;
import com.SocialPairly_Workflow_Manager.dto.AdminIdentityDocumentUserDto;
import com.SocialPairly_Workflow_Manager.dto.IdentityBackgroundRequest;
import com.SocialPairly_Workflow_Manager.dto.IdentityBackgroundResponse;
import com.SocialPairly_Workflow_Manager.dto.IdentitySectionDtos.*;
import com.SocialPairly_Workflow_Manager.entity.*;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.exception.UnprocessableEntityException;
import com.SocialPairly_Workflow_Manager.repository.*;
import com.SocialPairly_Workflow_Manager.util.PhoneNumberNormalizer;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import com.SocialPairly_Workflow_Manager.util.LogMasker;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class IdentityOnboardingService {

    private static final Logger log = LoggerFactory.getLogger(IdentityOnboardingService.class);

    public static final String ACTION_SAVE_LATER = "SAVE_LATER";
    public static final String ACTION_CONTINUE = "CONTINUE";
    public static final int MIN_AGE = 18;
    /** Upper bound for date of birth (rejects centuries-old dates while allowing elderly members). */
    public static final int MAX_AGE = 120;
    public static final long MAX_DOCUMENT_BYTES = 5L * 1024 * 1024;
    private static final int MAX_AUDIT_EVENTS = 200;
    private static final int MAX_CONSENT_EVENTS = 20;
    private static final int MAX_DOCUMENT_META = 50;
    private static final int MAX_PREVIOUS_ADDRESSES = 10;
    private static final int MAX_EDUCATIONS = 7;
    /** Exact years allowed (0–15). 16 means “15+ years”. */
    private static final int YEARS_IN_PROFESSION_MAX = 15;
    private static final int YEARS_IN_PROFESSION_PLUS = 16;
    /** ADO #1547 — event travel radius upper bound (miles). */
    private static final int MAX_EVENT_TRAVEL_RADIUS_MILES = 100;
    /** ADO #1555 — own + adopted children combined. */
    private static final int MAX_CHILDREN_COUNT = 10;
    /** Max number of pets (stored in pets_info as digits). */
    private static final int MAX_PETS_COUNT = 5;
    /** Max languages on Identity — each language code once. */
    private static final int MAX_LANGUAGES = 15;

    private static final Pattern NAME_PATTERN = Pattern.compile("^[\\p{L}][\\p{L} .'-]{0,59}$");
    private static final Pattern SSN_PATTERN = Pattern.compile("^\\d{3}-\\d{2}-\\d{4}$");
    private static final Set<String> DOCUMENT_PURPOSES = Set.of(
            "DL_FRONT", "DL_BACK", "SELFIE", "PASSPORT",
            "SAFETY_SUPPORT", "CIVIL_SUPPORT", "EDU_VERIFY", "EMP_VERIFY",
            "ID_FRONT", "ID_BACK"
    );
    private static final Set<String> ID_IMAGE_CONTENT_TYPES = Set.of(
            "image/jpeg", "image/jpg", "image/png", "image/webp"
    );
    private static final Set<String> PREFIXES = Set.of("", "Mr.", "Ms.", "Mrs.", "Dr.", "Other");
    /** Cache reference enums + countries to keep identity dropdown loads snappy (US-025). */
    private static final long REFERENCE_CACHE_TTL_MS = 5 * 60 * 1000L;
    private volatile Map<String, Object> referenceDataCache;
    private volatile long referenceDataCachedAtMs;
    private static final Set<String> SUFFIXES = Set.of("", "None", "Jr.", "Sr.", "II", "III");
    private static final Set<String> PRONOUNS = Set.of(
            "", "She/Her", "He/Him", "They/Them", "She/They", "He/They", "Prefer not to say", "Self-describe"
    );
    /** Free-text pronouns when the member chooses Self-describe (matches UI / DB column length 40). */
    private static final Pattern CUSTOM_PRONOUN_PATTERN =
            Pattern.compile("^[\\p{L}][\\p{L}0-9 .'/-]{0,39}$");
    private static final Set<String> GENDERS = Set.of(
            "", "Woman", "Man", "Non-binary", "Self-describe", "Prefer not to say",
            "Female", "Male", "Other"
    );
    private static final Set<String> GENDER_VISIBILITY = Set.of("HIDDEN", "MATCHES", "PUBLIC");
    private static final Set<String> CONTACT_METHODS = Set.of("", "EMAIL", "SMS", "PHONE", "ANY");
    private static final Set<String> BEST_TIMES = Set.of("", "MORNING", "AFTERNOON", "EVENING", "ANY");

    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final RefCountryRepository refCountryRepository;
    private final UserIdentityBackgroundRepository backgroundRepository;
    private final UserLifeProfileRepository lifeProfileRepository;
    private final UserIdentityComplianceRepository complianceRepository;
    private final UserIdentityComplianceBlobRepository blobRepository;
    private final ObjectMapper objectMapper;
    private final String defaultCountryCode;

    @Value("${app.sms.allow-shared-phone-numbers:false}")
    private boolean allowSharedPhoneNumbers;

    public IdentityOnboardingService(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            RefCountryRepository refCountryRepository,
            UserIdentityBackgroundRepository backgroundRepository,
            UserLifeProfileRepository lifeProfileRepository,
            UserIdentityComplianceRepository complianceRepository,
            UserIdentityComplianceBlobRepository blobRepository,
            ObjectMapper objectMapper,
            @Value("${app.sms.default-country-code:+91}") String defaultCountryCode
    ) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.refCountryRepository = refCountryRepository;
        this.backgroundRepository = backgroundRepository;
        this.lifeProfileRepository = lifeProfileRepository;
        this.complianceRepository = complianceRepository;
        this.blobRepository = blobRepository;
        this.objectMapper = objectMapper;
        this.defaultCountryCode = defaultCountryCode;
    }

    @Transactional(readOnly = true)
    public IdentityBackgroundResponse getIdentity(User user) {
        // Do not INSERT on read — read-only transactions forbid writes. The row is created on first save.
        UserProfile profile = profileRepository.findByUserId(user.getId()).orElseGet(() -> {
            UserProfile p = new UserProfile();
            p.setUser(user);
            p.setGenderShownToMatches("MATCHES");
            return p;
        });
        return toResponse(user, profile);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getReferenceData() {
        long now = System.currentTimeMillis();
        Map<String, Object> cached = referenceDataCache;
        if (cached != null && (now - referenceDataCachedAtMs) < REFERENCE_CACHE_TTL_MS) {
            return cached;
        }
        synchronized (this) {
            cached = referenceDataCache;
            if (cached != null && (now - referenceDataCachedAtMs) < REFERENCE_CACHE_TTL_MS) {
                return cached;
            }
            List<Map<String, String>> countries = refCountryRepository.findByActiveTrueOrderByNameAsc().stream()
                    .map(c -> {
                        Map<String, String> m = new LinkedHashMap<>();
                        m.put("code", c.getCode());
                        m.put("name", c.getName());
                        if (c.getPostalRegex() != null) {
                            m.put("postalRegex", c.getPostalRegex());
                        }
                        if (c.getPhoneCode() != null && !c.getPhoneCode().isBlank()) {
                            m.put("phoneCode", c.getPhoneCode());
                        }
                        return m;
                    })
                    .toList();
            Map<String, Object> payload = IdentityReferenceEnums.asReferencePayload(countries);
            referenceDataCache = payload;
            referenceDataCachedAtMs = System.currentTimeMillis();
            return payload;
        }
    }

    @Transactional
    public IdentityBackgroundResponse saveIdentity(User user, IdentityBackgroundRequest request) {
        String action = request.action() == null ? "" : request.action().trim().toUpperCase(Locale.ROOT);
        if (!ACTION_SAVE_LATER.equals(action) && !ACTION_CONTINUE.equals(action)) {
            log.warn("Identity save rejected for userId={}: invalid action={}",
                    user != null ? user.getId() : null, request.action());
            throw new BadRequestException("action must be SAVE_LATER or CONTINUE");
        }

        // Phase 1: background screening / consent is not offered — never gate saves on consent.
        // Phase 2: call requireBackgroundConsent(user) here when screening ships.
        // Background screening consent deferred to Phase 2 (#1561) — no longer required on save.

        log.info("Identity save started userId={} action={} contact={}",
                user != null ? user.getId() : null,
                action,
                LogMasker.identifier(user != null ? user.getEmail() : null));
        boolean strict = ACTION_CONTINUE.equals(action);
        try {
            validateAndApply(user, request, strict);

            UserProfile profile = ensureProfile(user);
            applyProfileFields(profile, request, strict);
            applySsn(user, request.ssn());
            applyIdDocument(user, request.idDocumentType(), request.idDocumentNumber());

            if (request.currentResidence() != null) {
                applyCurrentResidence(user, profile, request.currentResidence());
            }
            if (request.previousAddresses() != null) {
                applyPreviousAddresses(user, request.previousAddresses());
            }
            if (request.nationality() != null) {
                applyNationality(user, request.nationality());
            }
            if (request.immigration() != null) {
                applyImmigration(user, request.immigration());
            }
            if (request.relationship() != null) {
                applyRelationship(user, request.relationship());
            }
            if (request.family() != null) {
                applyFamily(user, request.family());
            }
            if (request.educations() != null) {
                applyEducations(profile, request.educations(), profile.getDateOfBirth());
            }
            if (request.career() != null) {
                applyCareer(user, profile, request.career());
            }
            if (request.financial() != null) {
                applyFinancial(user, request.financial());
            }
            if (request.safety() != null) {
                applySafety(user, request.safety());
            }
            if (request.civilJudgment() != null) {
                applyCivilJudgment(user, request.civilJudgment());
            }
            if (request.incomeRangeSharePreference() != null) {
                String pref = request.incomeRangeSharePreference().trim().toUpperCase(Locale.ROOT);
                validateAllowlistEnum("incomeRangeSharePreference", pref, IdentityReferenceEnums.SHARE_PREFERENCES);
                profile.setIncomeRangeSharePreference(pref);
            }

            if (strict) {
                requireContinueSections(user);
                profile.setOnboardingStep(OnboardingSteps.IDENTITY_COMPLETED);
                profile.setIdentityPage1CompletedAt(LocalDateTime.now());
                profile.setOnboardingStep(OnboardingSteps.PERSONALITY_IN_PROGRESS);
            } else if (!OnboardingSteps.isIdentityPage1Complete(
                    profile.getOnboardingStep(), profile.getIdentityPage1CompletedAt())) {
                profile.setOnboardingStep(OnboardingSteps.IDENTITY_IN_PROGRESS);
            }

            userRepository.save(user);
            profileRepository.save(profile);
            writeAudit(user, "IDENTITY_SAVE", action);

            log.info("Identity save completed userId={} action={} onboardingStep={}",
                    user.getId(), action, profile.getOnboardingStep());
            return toResponse(user, profile);
        } catch (BadRequestException | UnprocessableEntityException ex) {
            log.warn("Identity save rejected userId={} action={} reason={}",
                    user != null ? user.getId() : null, action, ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            log.error("Identity save failed unexpectedly userId={} action={}",
                    user != null ? user.getId() : null, action, ex);
            throw ex;
        }
    }

    @Transactional
    public Map<String, Object> uploadDocument(User user, MultipartFile file, String docPurpose) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("file is required");
        }
        if (file.getSize() > MAX_DOCUMENT_BYTES) {
            throw new BadRequestException("file exceeds maximum size of 5MB");
        }
        String purpose = trimToNull(docPurpose);
        if (purpose == null) {
            throw new BadRequestException("docPurpose is required");
        }
        purpose = purpose.trim().toUpperCase(Locale.ROOT);
        if (!DOCUMENT_PURPOSES.contains(purpose)) {
            throw new BadRequestException("Unsupported docPurpose");
        }

        final byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BadRequestException("Unable to read uploaded file");
        }
        if (bytes.length == 0) {
            throw new BadRequestException("file is empty");
        }

        String contentType = file.getContentType();
        if (contentType == null || contentType.isBlank()) {
            contentType = "application/octet-stream";
        } else {
            contentType = contentType.trim().toLowerCase(Locale.ROOT);
        }

        boolean idImagePurpose = "DL_FRONT".equals(purpose) || "DL_BACK".equals(purpose)
                || "ID_FRONT".equals(purpose) || "ID_BACK".equals(purpose)
                || "PASSPORT".equals(purpose) || "SELFIE".equals(purpose);
        if (idImagePurpose) {
            contentType = resolveIdImageContentType(file.getOriginalFilename(), contentType, bytes);
            if (!ID_IMAGE_CONTENT_TYPES.contains(contentType)) {
                throw new BadRequestException("ID document uploads must be image/jpeg, image/png, or image/webp");
            }
        }

        UserIdentityCompliance compliance = ensureCompliance(user);
        UserIdentityComplianceBlob blob = new UserIdentityComplianceBlob();
        blob.setCompliance(compliance);
        blob.setDocPurpose(purpose);
        blob.setContentType(contentType);
        blob.setFileSizeKb((int) Math.ceil(bytes.length / 1024.0));
        // Persist encrypted LONGBLOB in user_identity_compliance_blobs.storage_blob (no filesystem path).
        blob.setStorageBlob(bytes);
        UserIdentityComplianceBlob saved = blobRepository.save(blob);
        if (saved.getId() == null) {
            throw new BadRequestException("Document upload failed to persist");
        }

        appendDocumentMeta(compliance, saved);
        if ("DL_FRONT".equals(purpose) || "ID_FRONT".equals(purpose) || "PASSPORT".equals(purpose)) {
            compliance.setIdFrontBlobId(saved.getId());
        } else if ("DL_BACK".equals(purpose) || "ID_BACK".equals(purpose)) {
            compliance.setIdBackBlobId(saved.getId());
        }
        complianceRepository.save(compliance);

        writeAudit(user, "DOCUMENT_UPLOAD", purpose + ":" + saved.getId());
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("id", saved.getId());
        response.put("docPurpose", saved.getDocPurpose());
        response.put("contentType", saved.getContentType());
        response.put("fileSizeKb", saved.getFileSizeKb());
        response.put("storedAsDbBlob", Boolean.TRUE);
        response.put("byteLength", bytes.length);
        return response;
    }

    /**
     * Browsers sometimes omit Content-Type or send application/octet-stream.
     * Infer from filename / magic bytes so valid images still persist as DB blobs.
     */
    static String resolveIdImageContentType(String originalFilename, String declaredType, byte[] bytes) {
        String type = declaredType == null ? "" : declaredType.trim().toLowerCase(Locale.ROOT);
        if (ID_IMAGE_CONTENT_TYPES.contains(type)) {
            return type;
        }
        if (originalFilename != null) {
            String lower = originalFilename.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
            if (lower.endsWith(".png")) return "image/png";
            if (lower.endsWith(".webp")) return "image/webp";
        }
        if (bytes != null) {
            if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
                return "image/jpeg";
            }
            if (bytes.length >= 8 && bytes[0] == (byte) 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47) {
                return "image/png";
            }
            if (bytes.length >= 12
                    && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
                return "image/webp";
            }
        }
        return type.isBlank() ? "application/octet-stream" : type;
    }

    @Transactional
    public DocumentStreamResult streamDocument(User requester, Long documentId) {
        if (documentId == null) {
            throw new BadRequestException("document id is required");
        }
        UserIdentityComplianceBlob blob = blobRepository.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));

        User owner = blob.getCompliance().getUser();
        boolean isOwner = owner.getId().equals(requester.getId());
        boolean admin = requester.getRole() == Role.ADMIN;
        if (!isOwner && !admin) {
            throw new ResourceNotFoundException("Document not found");
        }
        if (blob.getStorageBlob() == null || blob.getStorageBlob().length == 0) {
            throw new ResourceNotFoundException("Document content not available");
        }

        String eventType = admin && !isOwner ? "ADMIN_SAFETY_VIEW" : "DOCUMENT_VIEW";
        writeAudit(owner, requester, eventType, "doc:" + documentId);

        String contentType = blob.getContentType() == null || blob.getContentType().isBlank()
                ? "application/octet-stream"
                : blob.getContentType();
        return new DocumentStreamResult(contentType, blob.getStorageBlob());
    }

    public record DocumentStreamResult(String contentType, byte[] bytes) {}

    private static final Set<String> ADMIN_ID_DOC_PURPOSES = Set.of(
            "DL_FRONT", "DL_BACK", "ID_FRONT", "ID_BACK", "PASSPORT"
    );

    /**
     * Admin hard-delete / takedown of a fake or mistaken identity document image.
     * Clears compliance front/back pointers when they reference this blob and records an audit event.
     */
    @Transactional
    public void adminDeleteIdentityDocument(Long documentId, String reason, User adminActor) {
        if (documentId == null) {
            throw new BadRequestException("document id is required");
        }
        String trimmedReason = reason == null ? "" : reason.trim();
        if (trimmedReason.isEmpty()) {
            throw new BadRequestException("Reason is required to delete an identity document");
        }
        if (trimmedReason.length() > 500) {
            throw new BadRequestException("Reason must be at most 500 characters");
        }

        UserIdentityComplianceBlob blob = blobRepository.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
        if (!ADMIN_ID_DOC_PURPOSES.contains(blob.getDocPurpose())) {
            throw new BadRequestException("Only government ID images can be removed from this screen");
        }

        UserIdentityCompliance compliance = blob.getCompliance();
        if (compliance == null || compliance.getUser() == null) {
            throw new ResourceNotFoundException("Document not found");
        }
        User owner = compliance.getUser();
        String purpose = blob.getDocPurpose();

        if (documentId.equals(compliance.getIdFrontBlobId())) {
            compliance.setIdFrontBlobId(null);
        }
        if (documentId.equals(compliance.getIdBackBlobId())) {
            compliance.setIdBackBlobId(null);
        }
        removeDocumentMetaEntry(compliance, documentId);

        blobRepository.delete(blob);
        complianceRepository.save(compliance);

        String ref = purpose + ":" + documentId + " reason=" + trimmedReason;
        writeAudit(owner, adminActor == null ? owner : adminActor, "ADMIN_ID_DOC_TAKEDOWN", ref);
    }

    private void removeDocumentMetaEntry(UserIdentityCompliance compliance, Long documentId) {
        List<Map<String, Object>> list = readMapList(compliance.getDocumentsMeta());
        if (list.isEmpty()) {
            return;
        }
        List<Map<String, Object>> kept = new ArrayList<>();
        for (Map<String, Object> entry : list) {
            Object idVal = entry.get("id");
            Long id = null;
            if (idVal instanceof Number n) {
                id = n.longValue();
            } else if (idVal != null) {
                try {
                    id = Long.parseLong(String.valueOf(idVal));
                } catch (NumberFormatException ignored) {
                    id = null;
                }
            }
            if (!documentId.equals(id)) {
                kept.add(entry);
            }
        }
        compliance.setDocumentsMeta(writeJson(kept));
    }

    /**
     * Admin catalog of government ID uploads grouped by user (metadata only; images via stream).
     */
    @Transactional(readOnly = true)
    public List<AdminIdentityDocumentUserDto> listIdentityDocumentsForAdmin() {
        List<UserIdentityComplianceBlob> blobs = blobRepository.findAllForAdminByPurposes(ADMIN_ID_DOC_PURPOSES);
        Map<Long, AdminIdentityDocumentUserDto> byUser = new LinkedHashMap<>();
        Map<Long, List<AdminIdentityDocumentItemDto>> docsByUser = new LinkedHashMap<>();

        for (UserIdentityComplianceBlob blob : blobs) {
            UserIdentityCompliance compliance = blob.getCompliance();
            if (compliance == null || compliance.getUser() == null) {
                continue;
            }
            User u = compliance.getUser();
            Long userId = u.getId();
            docsByUser.computeIfAbsent(userId, id -> new ArrayList<>()).add(
                    new AdminIdentityDocumentItemDto(
                            blob.getId(),
                            blob.getDocPurpose(),
                            blob.getContentType(),
                            blob.getFileSizeKb(),
                            blob.getCreatedAt() == null ? null : blob.getCreatedAt().toString(),
                            "/api/onboarding/identity/documents/" + blob.getId() + "/stream"
                    )
            );
            byUser.computeIfAbsent(userId, id -> new AdminIdentityDocumentUserDto(
                    userId,
                    u.getFirstName(),
                    u.getLastName(),
                    buildDisplayName(u),
                    u.getEmail(),
                    compliance.getIdDocumentType(),
                    maskIdDocumentNumber(compliance.getIdDocumentNumber()),
                    List.of()
            ));
        }

        List<AdminIdentityDocumentUserDto> result = new ArrayList<>();
        for (Map.Entry<Long, AdminIdentityDocumentUserDto> e : byUser.entrySet()) {
            AdminIdentityDocumentUserDto base = e.getValue();
            result.add(new AdminIdentityDocumentUserDto(
                    base.userId(),
                    base.firstName(),
                    base.lastName(),
                    base.displayName(),
                    base.email(),
                    base.idDocumentType(),
                    base.idDocumentNumberMasked(),
                    List.copyOf(docsByUser.getOrDefault(e.getKey(), List.of()))
            ));
        }
        return result;
    }

    private static String buildDisplayName(User u) {
        if (u.getPreferredName() != null && !u.getPreferredName().isBlank()) {
            return u.getPreferredName().trim();
        }
        String first = u.getFirstName() == null ? "" : u.getFirstName().trim();
        String last = u.getLastName() == null ? "" : u.getLastName().trim();
        String combined = (first + " " + last).trim();
        return combined.isEmpty() ? (u.getEmail() == null ? "User" : u.getEmail()) : combined;
    }

    private static String maskIdDocumentNumber(String raw) {
        String value = trimToNull(raw);
        if (value == null) {
            return null;
        }
        if (value.length() <= 4) {
            return "****";
        }
        return "*".repeat(Math.min(8, value.length() - 4)) + value.substring(value.length() - 4);
    }

    @Transactional
    public Map<String, Object> startVerification(User user) {
        UserIdentityCompliance compliance = ensureCompliance(user);

        if (compliance.getSessionId() == null || compliance.getSessionId().isBlank()) {
            compliance.setSessionId(UUID.randomUUID().toString());
        }
        if ("NOT_STARTED".equals(compliance.getOverallStatus())) {
            compliance.setOverallStatus("IN_PROGRESS");
        }
        compliance.setProvider("INTERNAL_V1");
        UserIdentityCompliance saved = complianceRepository.save(compliance);
        writeAudit(user, "VERIFY_STATUS_CHANGE", "start:" + saved.getOverallStatus());

        return Map.of(
                "provider", saved.getProvider(),
                "sessionId", saved.getSessionId(),
                "overallStatus", saved.getOverallStatus(),
                "nameStatus", saved.getNameStatus(),
                "ageStatus", saved.getAgeStatus(),
                "photoStatus", saved.getPhotoStatus()
        );
    }

    @Transactional
    public Map<String, Object> submitSelfie(User user, Long documentId, boolean faceMatchConfirmed) {
        UserIdentityCompliance compliance = complianceRepository.findByUserId(user.getId())
                .orElseThrow(() -> new BadRequestException("Verification session not started"));

        if (documentId != null) {
            UserIdentityComplianceBlob blob = blobRepository.findById(documentId)
                    .orElseThrow(() -> new BadRequestException("documentId not found"));
            if (!blob.getCompliance().getUser().getId().equals(user.getId())) {
                throw new BadRequestException("documentId does not belong to current user");
            }
            if (!"SELFIE".equalsIgnoreCase(blob.getDocPurpose())) {
                throw new BadRequestException("documentId must be a selfie upload");
            }
            if (compliance.getIdFrontBlobId() == null) {
                throw new BadRequestException("Upload ID document front (or passport) before verifying selfie");
            }
            compliance.setPhotoStatus(faceMatchConfirmed ? "VERIFIED" : "MISMATCH");
        } else {
            compliance.setPhotoStatus("IN_PROGRESS");
        }
        if ("NOT_STARTED".equals(compliance.getOverallStatus())) {
            compliance.setOverallStatus("IN_PROGRESS");
        }
        UserIdentityCompliance saved = complianceRepository.save(compliance);

        UserProfile profile = ensureProfile(user);
        profile.setIdentityPhotoVerificationStatus(saved.getPhotoStatus());
        if ("VERIFIED".equals(saved.getPhotoStatus())) {
            profile.setShowVerificationBadge(true);
        }
        profileRepository.save(profile);
        writeAudit(user, "VERIFY_STATUS_CHANGE", "selfie:" + saved.getPhotoStatus());

        return Map.of(
                "sessionId", saved.getSessionId() == null ? "" : saved.getSessionId(),
                "photoStatus", saved.getPhotoStatus(),
                "overallStatus", saved.getOverallStatus()
        );
    }

    @Transactional
    public Map<String, Object> handleVerificationWebhook(Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            throw new BadRequestException("webhook body is required");
        }
        Object sessionRaw = body.get("sessionId");
        if (sessionRaw == null) {
            sessionRaw = body.get("session_id");
        }
        if (sessionRaw == null || sessionRaw.toString().isBlank()) {
            throw new BadRequestException("sessionId is required");
        }
        String sessionId = sessionRaw.toString().trim();
        UserIdentityCompliance compliance = complianceRepository.findBySessionId(sessionId)
                .orElseThrow(() -> new BadRequestException("Unknown verification session"));

        Object statusRaw = body.get("status");
        if (statusRaw == null) {
            statusRaw = body.get("overallStatus");
        }
        if (statusRaw != null && !statusRaw.toString().isBlank()) {
            compliance.setOverallStatus(statusRaw.toString().trim().toUpperCase(Locale.ROOT));
        }
        if (body.get("photoStatus") != null) {
            compliance.setPhotoStatus(body.get("photoStatus").toString().trim().toUpperCase(Locale.ROOT));
        }
        if (body.get("nameStatus") != null) {
            compliance.setNameStatus(body.get("nameStatus").toString().trim().toUpperCase(Locale.ROOT));
        }
        if (body.get("ageStatus") != null) {
            compliance.setAgeStatus(body.get("ageStatus").toString().trim().toUpperCase(Locale.ROOT));
        }
        UserIdentityCompliance saved = complianceRepository.save(compliance);
        writeAudit(compliance.getUser(), "VERIFY_STATUS_CHANGE", "webhook:" + saved.getOverallStatus());

        return Map.of(
                "sessionId", saved.getSessionId(),
                "overallStatus", saved.getOverallStatus(),
                "photoStatus", saved.getPhotoStatus()
        );
    }

    @Transactional
    public Map<String, Object> acceptBackgroundConsent(User user, Boolean accepted, String documentVersion) {
        // Phase 1 HTTP route rejects this; method retained for Phase 2 and unit tests only.
        if (!Boolean.TRUE.equals(accepted)) {
            throw new BadRequestException("accepted must be true");
        }
        String version = trimToNull(documentVersion);
        if (version == null || !OnboardingSteps.BACKGROUND_CONSENT_DOCUMENT_VERSION.equals(version)) {
            throw new BadRequestException("Unsupported or missing documentVersion");
        }

        UserIdentityCompliance compliance = ensureCompliance(user);
        LocalDateTime acceptedAt = LocalDateTime.now();
        Map<String, Object> consent = new LinkedHashMap<>();
        consent.put("documentVersion", version);
        consent.put("accepted", true);
        consent.put("acceptedAt", acceptedAt.toString());
        consent.put("acceptedIp", null);
        consent.put("userAgentHash", null);
        consent.put("createdAt", acceptedAt.toString());
        appendJsonArray(compliance, "consents", compliance.getConsents(), consent, MAX_CONSENT_EVENTS);
        complianceRepository.save(compliance);
        writeAudit(user, "CONSENT_ACCEPTED", version);

        return Map.of(
                "accepted", true,
                "documentVersion", version,
                "acceptedAt", acceptedAt.toString()
        );
    }

    private void requireContinueSections(User user) {
        UserIdentityBackground background = backgroundRepository.findByUserId(user.getId())
                .orElseThrow(() -> new BadRequestException("currentResidence is required"));
        if (trimToNull(background.getLine1()) == null
                || trimToNull(background.getCity()) == null
                || trimToNull(background.getStateRegion()) == null
                || trimToNull(background.getPostalCode()) == null
                || trimToNull(background.getCountryCode()) == null) {
            throw new BadRequestException(
                    "currentResidence requires line1, city, stateRegion, postalCode, and countryCode");
        }

        UserLifeProfile life = lifeProfileRepository.findByUserId(user.getId())
                .orElseThrow(() -> new BadRequestException("relationship.maritalStatus is required"));
        if (trimToNull(life.getMaritalStatus()) == null) {
            throw new BadRequestException("relationship.maritalStatus is required");
        }
    }

    // Phase 2: re-introduce requireBackgroundConsent(user) on saveIdentity when screening ships.

    private void applySsn(User user, String rawSsn) {
        String trimmed = trimToNull(rawSsn);
        if (trimmed == null) {
            return;
        }
        if (trimmed.contains("*")) {
            return;
        }
        String normalized = normalizeSsn(trimmed);
        UserIdentityCompliance compliance = ensureCompliance(user);
        compliance.setSsn(normalized);
        complianceRepository.save(compliance);
    }

    private static final Set<String> ID_DOCUMENT_TYPES = Set.of(
            "DRIVER_LICENSE", "STATE_ID", "PASSPORT"
    );

    private void applyIdDocument(User user, String rawType, String rawNumber) {
        String type = trimToNull(rawType);
        String number = trimToNull(rawNumber);
        if (type == null && number == null) {
            return;
        }
        if (type != null) {
            type = type.toUpperCase(Locale.ROOT);
            if (!ID_DOCUMENT_TYPES.contains(type)) {
                throw new BadRequestException("idDocumentType must be DRIVER_LICENSE, STATE_ID, or PASSPORT");
            }
        }
        if (number != null && number.length() > 100) {
            throw new BadRequestException("idDocumentNumber is too long");
        }
        String effectiveType = type != null ? type : ensureCompliance(user).getIdDocumentType();
        if (number != null && effectiveType != null) {
            String upper = effectiveType.toUpperCase(Locale.ROOT);
            if (("DRIVER_LICENSE".equals(upper) || "STATE_ID".equals(upper))
                    && !STATE_OR_DL_NUMBER.matcher(number).matches()) {
                throw new BadRequestException(
                        "STATE_ID".equals(upper)
                                ? "State ID number must be exactly 8 letters or numbers (no special characters)"
                                : "Driver's license number must be exactly 8 letters or numbers (no special characters)"
                );
            }
        }
        UserIdentityCompliance compliance = ensureCompliance(user);
        if (type != null) {
            compliance.setIdDocumentType(type);
        }
        if (number != null) {
            String upperType = (type != null ? type : compliance.getIdDocumentType());
            if (upperType != null) {
                String t = upperType.toUpperCase(Locale.ROOT);
                if ("DRIVER_LICENSE".equals(t) || "STATE_ID".equals(t)) {
                    number = number.toUpperCase(Locale.ROOT);
                }
            }
            compliance.setIdDocumentNumber(number);
        }
        complianceRepository.save(compliance);
    }

    static String normalizeSsn(String raw) {
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() != 9) {
            throw new BadRequestException("SSN must be in XXX-XX-XXXX format");
        }
        String formatted = digits.substring(0, 3) + "-" + digits.substring(3, 5) + "-" + digits.substring(5);
        if (!SSN_PATTERN.matcher(formatted).matches()) {
            throw new BadRequestException("SSN must be in XXX-XX-XXXX format");
        }
        return formatted;
    }

    static String maskSsn(String ssn) {
        if (ssn == null || ssn.length() < 4) {
            return null;
        }
        return "***-**-" + ssn.substring(ssn.length() - 4);
    }

    private UserIdentityBackground ensureBackground(User user) {
        return backgroundRepository.findByUserId(user.getId())
                .orElseGet(() -> {
                    UserIdentityBackground bg = new UserIdentityBackground();
                    bg.setUser(user);
                    return backgroundRepository.save(bg);
                });
    }

    private UserLifeProfile ensureLife(User user) {
        return lifeProfileRepository.findByUserId(user.getId())
                .orElseGet(() -> {
                    UserLifeProfile life = new UserLifeProfile();
                    life.setUser(user);
                    return lifeProfileRepository.save(life);
                });
    }

    private UserIdentityCompliance ensureCompliance(User user) {
        return complianceRepository.findByUserId(user.getId())
                .orElseGet(() -> {
                    UserIdentityCompliance c = new UserIdentityCompliance();
                    c.setUser(user);
                    c.setProvider("INTERNAL_V1");
                    c.setOverallStatus("NOT_STARTED");
                    c.setNameStatus("NOT_STARTED");
                    c.setAgeStatus("NOT_STARTED");
                    c.setPhotoStatus("NOT_STARTED");
                    return complianceRepository.save(c);
                });
    }

    private void applyCurrentResidence(User user, UserProfile profile, CurrentResidenceDto dto) {
        validateMonth("moveInMonth", dto.moveInMonth());
        if (dto.residenceType() != null && !dto.residenceType().isBlank()) {
            validateAllowlistEnum("residenceType", dto.residenceType().trim().toUpperCase(Locale.ROOT),
                    IdentityReferenceEnums.RESIDENCE_TYPES);
        }
        if (dto.willingToRelocate() != null && !dto.willingToRelocate().isBlank()) {
            validateAllowlistEnum("willingToRelocate", dto.willingToRelocate().trim().toUpperCase(Locale.ROOT),
                    IdentityReferenceEnums.RELOCATE_PREFS);
        }

        String countryCode = normalizeCountryCode(dto.countryCode());
        String postalCode = trimToNull(dto.postalCode());
        validatePostalCode(countryCode, postalCode);

        UserIdentityBackground background = ensureBackground(user);
        background.setLine1(trimToNull(dto.line1()));
        background.setLine2(trimToNull(dto.line2()));
        background.setUnit(trimToNull(dto.unit()));
        background.setCity(trimToNull(dto.city()));
        background.setStateRegion(trimToNull(dto.stateRegion()));
        background.setPostalCode(postalCode);
        background.setCountryCode(countryCode);
        if (dto.residenceType() != null) {
            background.setResidenceType(blankToNull(dto.residenceType().trim().toUpperCase(Locale.ROOT)));
        }
        background.setMoveInMonth(dto.moveInMonth());
        background.setMoveInYear(dto.moveInYear());
        if (dto.willingToRelocate() != null) {
            background.setWillingToRelocate(blankToNull(dto.willingToRelocate().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.eventTravelRadiusMiles() != null) {
            int radius = dto.eventTravelRadiusMiles();
            if (radius < 0 || radius > MAX_EVENT_TRAVEL_RADIUS_MILES) {
                throw new BadRequestException(
                        "eventTravelRadiusMiles must be between 0 and " + MAX_EVENT_TRAVEL_RADIUS_MILES);
            }
        }
        background.setEventTravelRadiusMiles(dto.eventTravelRadiusMiles());

        boolean relocateNo = background.getWillingToRelocate() != null
                && "NO".equalsIgnoreCase(background.getWillingToRelocate());
        if (relocateNo) {
            log.debug("Clearing preferred future locations because willingToRelocate=NO userId={}", user.getId());
            background.setPreferredRelocateLocations(writeJson(List.of()));
        } else {
            validatePreferredFutureLocations(dto.preferredFutureLocations());

            List<Map<String, Object>> preferred = new ArrayList<>();
            if (dto.preferredFutureLocations() != null) {
                for (PreferredFutureLocationDto group : dto.preferredFutureLocations()) {
                    String state = trimToNull(group.state());
                    if (state == null) {
                        continue;
                    }
                    List<String> cities = new ArrayList<>();
                    if (group.cities() != null) {
                        for (String city : group.cities()) {
                            String trimmedCity = trimToNull(city);
                            if (trimmedCity != null) {
                                cities.add(trimmedCity);
                            }
                        }
                    }
                    if (cities.isEmpty()) {
                        continue;
                    }
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("state", state);
                    row.put("cities", cities);
                    preferred.add(row);
                }
            }
            background.setPreferredRelocateLocations(writeJson(preferred));
        }
        backgroundRepository.save(background);

        profile.setLocationCity(background.getCity());
        profile.setLocationCountry(resolveCountryName(background.getCountryCode()));
        user.setAddress(buildPrivateAddressSummary(background));
    }

    private void applyPreviousAddresses(User user, List<PreviousAddressDto> addresses) {
        UserIdentityBackground background = ensureBackground(user);
        if (addresses.isEmpty()) {
            background.setPreviousAddresses(writeJson(List.of()));
            backgroundRepository.save(background);
            return;
        }
        if (addresses.size() > MAX_PREVIOUS_ADDRESSES) {
            throw new BadRequestException("A maximum of " + MAX_PREVIOUS_ADDRESSES
                    + " previous addresses is allowed");
        }
        String currentFp = addressFingerprint(
                background.getLine1(),
                background.getLine2(),
                background.getUnit(),
                background.getCity(),
                background.getStateRegion(),
                background.getPostalCode(),
                background.getCountryCode()
        );
        boolean currentHasIdentity = addressHasIdentity(
                background.getLine1(),
                background.getCity(),
                background.getStateRegion(),
                background.getPostalCode()
        );
        Set<String> seenPreviousFp = new HashSet<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PreviousAddressDto dto : addresses) {
            validateMonth("fromMonth", dto.fromMonth());
            validateMonth("toMonth", dto.toMonth());
            validateYearRange("previous address", dto.fromMonth(), dto.fromYear(), dto.toMonth(), dto.toYear());
            String countryCode = normalizeCountryCode(dto.countryCode());
            validatePostalCode(countryCode, trimToNull(dto.postalCode()));
            if (dto.residenceType() != null && !dto.residenceType().isBlank()) {
                validateAllowlistEnum("residenceType", dto.residenceType().trim().toUpperCase(Locale.ROOT),
                        IdentityReferenceEnums.RESIDENCE_TYPES);
            }

            String line1 = trimToNull(dto.line1());
            String line2 = trimToNull(dto.line2());
            String unit = trimToNull(dto.unit());
            String city = trimToNull(dto.city());
            String stateRegion = trimToNull(dto.stateRegion());
            String postalCode = trimToNull(dto.postalCode());
            if (addressHasIdentity(line1, city, stateRegion, postalCode)) {
                String fp = addressFingerprint(line1, line2, unit, city, stateRegion, postalCode, countryCode);
                if (currentHasIdentity && fp.equals(currentFp)) {
                    log.warn("Rejected previous address matching current residence for userId={}", user.getId());
                    throw new BadRequestException(
                            "Previous address cannot be the same as your current residence");
                }
                if (!seenPreviousFp.add(fp)) {
                    log.warn("Rejected duplicate previous address for userId={}", user.getId());
                    throw new BadRequestException("Duplicate previous addresses are not allowed");
                }
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("line1", line1);
            row.put("line2", line2);
            row.put("unit", unit);
            row.put("city", city);
            row.put("stateRegion", stateRegion);
            row.put("countryCode", countryCode);
            row.put("postalCode", postalCode);
            row.put("residenceType", dto.residenceType() == null || dto.residenceType().isBlank()
                    ? null
                    : dto.residenceType().trim().toUpperCase(Locale.ROOT));
            row.put("fromMonth", dto.fromMonth());
            row.put("fromYear", dto.fromYear());
            row.put("toMonth", dto.toMonth());
            row.put("toYear", dto.toYear());
            row.put("reasonForMoving", trimToNull(dto.reasonForMoving()));
            rows.add(row);
        }
        background.setPreviousAddresses(writeJson(rows));
        backgroundRepository.save(background);
    }

    private void applyNationality(User user, NationalityDto dto) {
        String primary = normalizeCountryCode(dto.primaryNationality());
        Set<String> additional = new LinkedHashSet<>();
        if (dto.additionalNationalities() != null) {
            for (String code : dto.additionalNationalities()) {
                String normalized = normalizeCountryCode(code);
                if (normalized == null) continue;
                if (!additional.add(normalized)) {
                    throw new BadRequestException("Duplicate nationality codes are not allowed");
                }
            }
        }
        if (primary != null && additional.contains(primary)) {
            throw new BadRequestException("Duplicate nationality codes are not allowed");
        }

        UserIdentityBackground background = ensureBackground(user);
        background.setCountryOfBirth(normalizeCountryCode(dto.countryOfBirth()));
        background.setPrimaryNationality(primary);
        background.setCountryOfCitizenship(normalizeCountryCode(dto.countryOfCitizenship()));
        background.setAdditionalNationalities(writeJson(new ArrayList<>(additional)));

        List<Map<String, Object>> languages = new ArrayList<>();
        Set<String> seenLanguageCodes = new LinkedHashSet<>();
        if (dto.languages() != null) {
            for (LanguageDto lang : dto.languages()) {
                String code = trimToNull(lang.languageCode());
                if (code == null) continue;
                String normalized = code.toLowerCase(Locale.ROOT);
                if (!seenLanguageCodes.add(normalized)) {
                    throw new BadRequestException("Each language can only be added once");
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("languageCode", normalized);
                String proficiency = trimToNull(lang.proficiency());
                if (proficiency != null) {
                    validateAllowlistEnum("proficiency", proficiency.toUpperCase(Locale.ROOT),
                            IdentityReferenceEnums.PROFICIENCY_LEVELS);
                    proficiency = proficiency.toUpperCase(Locale.ROOT);
                }
                row.put("proficiency", proficiency);
                languages.add(row);
            }
        }
        if (languages.size() > MAX_LANGUAGES) {
            throw new BadRequestException("A maximum of " + MAX_LANGUAGES + " languages is allowed");
        }
        background.setLanguages(writeJson(languages));
        backgroundRepository.save(background);
    }

    private static final Set<String> NON_CITIZEN_RESIDENCY = Set.of(
            "PERMANENT_RESIDENT", "WORK_AUTHORIZED", "STUDENT", "TEMPORARY_RESIDENT");

    /**
     * Blocks contradictory nationality + immigration combinations. Only checks when the member has
     * listed at least one nationality, so partially filled forms are not rejected.
     */
    static void validateNationalityImmigrationConsistency(String residenceCountry,
                                                          String residencyCategory,
                                                          String sponsorship,
                                                          Set<String> heldNationalities) {
        if ("CITIZEN".equals(residencyCategory) && "YES".equals(sponsorship)) {
            throw new BadRequestException(
                    "Citizens do not need visa sponsorship in their country of residence. "
                            + "Set future sponsorship to No or Prefer not to say.");
        }
        if (residenceCountry == null || residencyCategory == null || heldNationalities.isEmpty()) {
            return;
        }
        boolean holdsResidenceNationality = heldNationalities.contains(residenceCountry);
        if ("CITIZEN".equals(residencyCategory) && !holdsResidenceNationality) {
            throw new BadRequestException(
                    "Residency category is Citizen, but your current country of residence is not one of your "
                            + "nationalities. Add it to your nationalities or choose another residency category.");
        }
        if (NON_CITIZEN_RESIDENCY.contains(residencyCategory) && holdsResidenceNationality) {
            throw new BadRequestException(
                    "You hold nationality of your current country of residence, so the residency category "
                            + "should be Citizen.");
        }
    }

    private void applyImmigration(User user, ImmigrationDto dto) {
        if (dto.residencyCategory() != null && !dto.residencyCategory().isBlank()) {
            validateAllowlistEnum("residencyCategory", dto.residencyCategory().trim().toUpperCase(Locale.ROOT),
                    IdentityReferenceEnums.RESIDENCY_CATEGORIES);
        }
        validateOptionalYesNoPrefer("internationalRelocationPref", dto.internationalRelocationPref());
        validateOptionalYesNoPrefer("futureSponsorshipRequired", dto.futureSponsorshipRequired());
        validateOptionalYesNoPrefer("openToPartnerAbroad", dto.openToPartnerAbroad());

        UserIdentityBackground background = ensureBackground(user);
        background.setCurrentCountryOfResidence(normalizeCountryCode(dto.currentCountryOfResidence()));
        if (dto.residencyCategory() != null) {
            background.setResidencyCategory(blankToNull(dto.residencyCategory().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.internationalRelocationPref() != null) {
            background.setInternationalRelocationPref(
                    blankToNull(dto.internationalRelocationPref().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.futureSponsorshipRequired() != null) {
            background.setFutureSponsorshipRequired(
                    blankToNull(dto.futureSponsorshipRequired().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.openToPartnerAbroad() != null) {
            background.setOpenToPartnerAbroad(blankToNull(dto.openToPartnerAbroad().trim().toUpperCase(Locale.ROOT)));
        }
        Set<String> heldNationalities = new LinkedHashSet<>();
        if (background.getPrimaryNationality() != null) heldNationalities.add(background.getPrimaryNationality());
        if (background.getCountryOfCitizenship() != null) heldNationalities.add(background.getCountryOfCitizenship());
        for (String code : readStringList(background.getAdditionalNationalities())) {
            String normalized = normalizeCountryCode(code);
            if (normalized != null) heldNationalities.add(normalized);
        }
        validateNationalityImmigrationConsistency(
                background.getCurrentCountryOfResidence(),
                background.getResidencyCategory(),
                background.getFutureSponsorshipRequired(),
                heldNationalities);
        List<String> preferred = new ArrayList<>();
        if (dto.preferredFutureCountries() != null) {
            for (String code : dto.preferredFutureCountries()) {
                String normalized = normalizeCountryCode(code);
                if (normalized != null) {
                    preferred.add(normalized);
                }
            }
        }
        background.setPreferredFutureCountries(writeJson(preferred));
        backgroundRepository.save(background);
    }

    private void applyRelationship(User user, RelationshipDto dto) {
        if (dto.maritalStatus() != null && !dto.maritalStatus().isBlank()) {
            validateAllowlistEnum("maritalStatus", dto.maritalStatus().trim().toUpperCase(Locale.ROOT),
                    IdentityReferenceEnums.MARITAL_STATUSES);
        }
        if (dto.previousMarriagesCount() != null && dto.divorcesCount() != null
                && dto.divorcesCount() > dto.previousMarriagesCount()) {
            throw new BadRequestException("divorcesCount cannot exceed previousMarriagesCount");
        }
        validateOptionalYesNoPrefer("coParenting", dto.coParenting());
        validateOptionalApproxYear(
                "mostRecentDivorceYear",
                dto.mostRecentDivorceYear(),
                dateOfBirthFor(user));
        if (dto.relationshipModelPref() != null && !dto.relationshipModelPref().isBlank()) {
            validateAllowlistEnum("relationshipModelPref",
                    dto.relationshipModelPref().trim().toUpperCase(Locale.ROOT),
                    IdentityReferenceEnums.RELATIONSHIP_MODEL_PREFS);
        }

        UserLifeProfile life = ensureLife(user);
        String coParenting = dto.coParenting() == null ? null : dto.coParenting().trim().toUpperCase(Locale.ROOT);
        if ("YES".equals(coParenting)) {
            String hasChildren = life.getHasChildren() == null ? null : life.getHasChildren().trim().toUpperCase(Locale.ROOT);
            Integer childrenCount = life.getChildrenCount();
            if (!"YES".equals(hasChildren)) {
                throw new BadRequestException("Co-parenting requires hasChildren = YES");
            }
            if (childrenCount == null || childrenCount < 1) {
                throw new BadRequestException("Co-parenting requires childrenCount of at least 1");
            }
        }
        if (dto.maritalStatus() != null) {
            life.setMaritalStatus(blankToNull(dto.maritalStatus().trim().toUpperCase(Locale.ROOT)));
        }
        life.setPreviousMarriagesCount(dto.previousMarriagesCount());
        life.setDivorcesCount(dto.divorcesCount());
        life.setAnnulmentsCount(dto.annulmentsCount());
        life.setCurrentlySeparated(dto.currentlySeparated());
        life.setDivorceFinalized(dto.divorceFinalized());
        life.setMostRecentDivorceYear(dto.mostRecentDivorceYear());
        life.setCoParenting(trimToNull(dto.coParenting()));
        life.setUnresolvedCommitments(trimToNull(dto.unresolvedCommitments()));
        life.setRelationshipModelPref(trimToNull(dto.relationshipModelPref()));
        lifeProfileRepository.save(life);
    }

    private void applyFamily(User user, FamilyDto dto) {
        validateOptionalYesNoPrefer("hasChildren", dto.hasChildren());
        validateOptionalYesNoPrefer("futureChildrenPref", dto.futureChildrenPref());
        validateOptionalYesNoPrefer("openToPartnerWithChildren", dto.openToPartnerWithChildren());
        validateOptionalYesNoPrefer("adoptionPref", dto.adoptionPref());
        validateOptionalYesNoPrefer("fosterPref", dto.fosterPref());

        if (dto.childAgeRanges() != null) {
            for (String range : dto.childAgeRanges()) {
                if (range == null || range.isBlank()) continue;
                validateAllowlistEnum("childAgeRanges", range.trim().toUpperCase(Locale.ROOT),
                        IdentityReferenceEnums.CHILD_AGE_RANGES);
            }
        }

        UserLifeProfile life = ensureLife(user);
        String hasChildren = dto.hasChildren() == null ? null : dto.hasChildren().trim().toUpperCase(Locale.ROOT);
        String coParenting = life.getCoParenting() == null ? null : life.getCoParenting().trim().toUpperCase(Locale.ROOT);
        if ("YES".equals(coParenting) && !"YES".equals(hasChildren)) {
            throw new BadRequestException("Co-parenting requires hasChildren = YES");
        }
        if (dto.hasChildren() != null) {
            life.setHasChildren(blankToNull(hasChildren));
        }
        if (dto.childrenCount() != null) {
            int count = dto.childrenCount();
            if (count < 0 || count > MAX_CHILDREN_COUNT) {
                throw new BadRequestException(
                        "childrenCount (own and adopted combined) must be between 0 and " + MAX_CHILDREN_COUNT);
            }
            if (("YES".equals(hasChildren) || "YES".equals(coParenting)) && count < 1) {
                throw new BadRequestException("childrenCount must be at least 1 when hasChildren or coParenting is YES");
            }
        } else if ("YES".equals(hasChildren) || "YES".equals(coParenting)) {
            throw new BadRequestException("childrenCount is required when hasChildren or coParenting is YES");
        }
        life.setChildrenCount(dto.childrenCount());
        life.setChildrenLiveWithUser(trimToNull(dto.childrenLiveWithUser()));
        life.setCustodyArrangement(trimToNull(dto.custodyArrangement()));
        if (dto.futureChildrenPref() != null) {
            life.setFutureChildrenPref(blankToNull(dto.futureChildrenPref().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.openToPartnerWithChildren() != null) {
            life.setOpenToPartnerWithChildren(
                    blankToNull(dto.openToPartnerWithChildren().trim().toUpperCase(Locale.ROOT)));
        }
        life.setPreferredFutureChildrenCount(dto.preferredFutureChildrenCount());
        if (dto.adoptionPref() != null) {
            life.setAdoptionPref(blankToNull(dto.adoptionPref().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.fosterPref() != null) {
            life.setFosterPref(blankToNull(dto.fosterPref().trim().toUpperCase(Locale.ROOT)));
        }
        life.setElderCare(trimToNull(dto.elderCare()));
        life.setOtherDependents(trimToNull(dto.otherDependents()));
        String petsInfo = trimToNull(dto.petsInfo());
        if (petsInfo != null && petsInfo.chars().allMatch(Character::isDigit)) {
            int petsCount = Integer.parseInt(petsInfo);
            if (petsCount < 0 || petsCount > MAX_PETS_COUNT) {
                throw new BadRequestException(
                        "petsInfo (number of pets) must be between 0 and " + MAX_PETS_COUNT);
            }
        }
        life.setPetsInfo(petsInfo);

        List<String> ranges = new ArrayList<>();
        if (dto.childAgeRanges() != null) {
            for (String range : dto.childAgeRanges()) {
                String normalized = trimToNull(range);
                if (normalized != null) {
                    ranges.add(normalized.toUpperCase(Locale.ROOT));
                }
            }
        }
        life.setChildAgeRanges(writeJson(ranges));
        lifeProfileRepository.save(life);
    }

    private static final int EDUCATION_MIN_YEAR = 1970;
    /** Earliest education start relative to birth year (blocks start = DOB year). */
    static final int MIN_EDUCATION_START_AGE_YEARS = 5;
    private static final Pattern EDUCATION_CITY_PATTERN = Pattern.compile("^[\\p{L}][\\p{L} ]{0,119}$");
    private static final Pattern EDUCATION_TEXT_PATTERN = Pattern.compile("^[\\p{L}][\\p{L} ]{0,254}$");
    private static final Pattern PREFERRED_LOCATION_TEXT_PATTERN =
            Pattern.compile("^[\\p{L}][\\p{L} .'-]{0,119}$");
    private static final int MAX_PREFERRED_FUTURE_STATES = 5;
    private static final int MAX_PREFERRED_FUTURE_CITIES = 50;

    private void applyEducations(UserProfile profile, List<EducationDto> educations, LocalDate dateOfBirth) {
        profile.getEducations().clear();
        LocalDate today = LocalDate.now();
        int currentYear = today.getYear();
        int currentMonthKey = currentYear * 12 + today.getMonthValue();
        Integer dobYear = dateOfBirth == null ? null : dateOfBirth.getYear();
        int filledCount = 0;
        Set<String> seenEducationFp = new HashSet<>();
        for (EducationDto dto : educations) {
            String institution = trimToNull(dto.institution());
            if (institution == null) {
                continue;
            }
            filledCount++;
            if (filledCount > MAX_EDUCATIONS) {
                log.warn("Rejected education save: more than {} entries", MAX_EDUCATIONS);
                throw new BadRequestException("A maximum of " + MAX_EDUCATIONS
                        + " education entries is allowed");
            }
            String eduFp = educationFingerprint(dto, institution);
            if (!seenEducationFp.add(eduFp)) {
                log.warn("Rejected identical education entry institution={}", institution);
                throw new BadRequestException("Identical education entries are not allowed");
            }
            if (dto.educationLevel() != null && !dto.educationLevel().isBlank()) {
                validateAllowlistEnum("educationLevel", dto.educationLevel().trim().toUpperCase(Locale.ROOT),
                        IdentityReferenceEnums.EDUCATION_LEVELS);
            }

            validateEducationTextField("institution", institution, EDUCATION_TEXT_PATTERN);
            validateEducationTextField("degree", trimToNull(dto.degree()), EDUCATION_TEXT_PATTERN);
            validateEducationTextField("fieldOfStudy", trimToNull(dto.fieldOfStudy()), EDUCATION_TEXT_PATTERN);
            validateEducationTextField("honors", trimToNull(dto.honors()), EDUCATION_TEXT_PATTERN);
            validateEducationTextField("city", trimToNull(dto.city()), EDUCATION_CITY_PATTERN);

            validateMonth("startMonth", dto.startMonth());
            validateEducationYear("startYear", dto.startYear(), currentYear, dobYear, true);
            rejectFutureMonth("Start month", dto.startMonth(), dto.startYear(), currentMonthKey);

            boolean currentlyStudying = Boolean.TRUE.equals(dto.currentlyStudying());
            Integer graduationMonth = currentlyStudying ? null : dto.graduationMonth();
            Integer graduationYear = currentlyStudying ? null : dto.graduationYear();
            if (!currentlyStudying) {
                validateMonth("graduationMonth", graduationMonth);
                validateEducationYear("graduationYear", graduationYear, currentYear, dobYear, false);
                rejectFutureMonth("Graduation month", graduationMonth, graduationYear, currentMonthKey);
                if (dto.startYear() != null && graduationYear != null && graduationYear < dto.startYear()) {
                    throw new BadRequestException("Graduation year cannot be before start year");
                }
                if (dto.startYear() != null && graduationYear != null) {
                    boolean bothMonths = dto.startMonth() != null && graduationMonth != null;
                    if (!bothMonths && graduationYear <= dto.startYear()) {
                        throw new BadRequestException("Graduation year must be after start year");
                    }
                    int startKey = dto.startYear() * 12 + (dto.startMonth() == null ? 1 : dto.startMonth());
                    int endKey = graduationYear * 12 + (graduationMonth == null ? 1 : graduationMonth);
                    if (bothMonths && endKey <= startKey) {
                        throw new BadRequestException("Graduation date must be after start date");
                    }
                }
            }

            Education edu = new Education();
            edu.setProfile(profile);
            edu.setInstitution(institution);
            edu.setDegree(trimToNull(dto.degree()));
            edu.setFieldOfStudy(trimToNull(dto.fieldOfStudy()));
            edu.setCity(trimToNull(dto.city()));
            edu.setCountryCode(normalizeCountryCode(dto.countryCode()));
            edu.setStartMonth(dto.startMonth());
            edu.setStartYear(dto.startYear());
            edu.setGraduationMonth(graduationMonth);
            edu.setEndYear(graduationYear);
            if (dto.educationLevel() != null) {
                edu.setEducationLevel(blankToNull(dto.educationLevel().trim().toUpperCase(Locale.ROOT)));
            }
            edu.setCurrentlyStudying(currentlyStudying);
            edu.setHonors(trimToNull(dto.honors()));
            edu.setShowInstitutionPublicly(Boolean.TRUE.equals(dto.showInstitutionPublicly()));
            edu.setVerificationDocumentId(dto.verificationDocumentId());
            profile.getEducations().add(edu);
        }
    }

    private static void rejectFutureMonth(String label, Integer month, Integer year, int currentMonthKey) {
        if (month == null || year == null) {
            return;
        }
        if (year * 12 + month > currentMonthKey) {
            throw new BadRequestException(label + " cannot be in the future");
        }
    }

    private void validateEducationYear(
            String field, Integer year, int currentYear, Integer dobYear, boolean startYear) {
        if (year == null) {
            return;
        }
        if (year < EDUCATION_MIN_YEAR || year > currentYear) {
            throw new BadRequestException(field + " must be between " + EDUCATION_MIN_YEAR + " and " + currentYear);
        }
        if (startYear && dobYear != null && year < dobYear + MIN_EDUCATION_START_AGE_YEARS) {
            throw new BadRequestException(
                    "Start year must be at least " + MIN_EDUCATION_START_AGE_YEARS
                            + " years after date of birth");
        }
        if (!startYear && dobYear != null && year < dobYear) {
            throw new BadRequestException(field + " cannot be earlier than date of birth");
        }
    }

    private void validatePreferredFutureLocations(List<PreferredFutureLocationDto> locations) {
        if (locations == null || locations.isEmpty()) {
            return;
        }
        if (locations.size() > MAX_PREFERRED_FUTURE_STATES) {
            throw new BadRequestException("A maximum of " + MAX_PREFERRED_FUTURE_STATES
                    + " states is allowed for preferred future locations");
        }
        int totalCities = 0;
        Set<String> seenStates = new HashSet<>();
        for (PreferredFutureLocationDto group : locations) {
            String state = trimToNull(group.state());
            if (state == null) {
                throw new BadRequestException("State is required for preferred future locations");
            }
            validateEducationTextField("preferredFutureLocations.state", state, PREFERRED_LOCATION_TEXT_PATTERN);
            String stateKey = state.toLowerCase(Locale.ROOT);
            if (!seenStates.add(stateKey)) {
                throw new BadRequestException("Duplicate states are not allowed in preferred future locations");
            }
            List<String> cities = group.cities() == null ? List.of() : group.cities();
            if (cities.isEmpty()) {
                throw new BadRequestException("At least one city is required per state in preferred future locations");
            }
            Set<String> seenCities = new HashSet<>();
            for (String cityRaw : cities) {
                String city = trimToNull(cityRaw);
                if (city == null) {
                    continue;
                }
                validateEducationTextField("preferredFutureLocations.city", city, PREFERRED_LOCATION_TEXT_PATTERN);
                if (!seenCities.add(city.toLowerCase(Locale.ROOT))) {
                    throw new BadRequestException("Duplicate cities are not allowed within the same state");
                }
                totalCities++;
            }
        }
        if (totalCities > MAX_PREFERRED_FUTURE_CITIES) {
            throw new BadRequestException("A maximum of " + MAX_PREFERRED_FUTURE_CITIES
                    + " cities is allowed across preferred future locations");
        }
    }

    private void validateEducationTextField(String field, String value, Pattern pattern) {
        if (value == null) {
            return;
        }
        if (!pattern.matcher(value).matches()) {
            throw new BadRequestException(field + " may contain letters and spaces only");
        }
    }

    private void applyCareer(User user, UserProfile profile, CareerDto dto) {
        if (dto.employmentStatus() != null && !dto.employmentStatus().isBlank()) {
            validateAllowlistEnum("employmentStatus", dto.employmentStatus().trim().toUpperCase(Locale.ROOT),
                    IdentityReferenceEnums.EMPLOYMENT_STATUSES);
        }

        validateCareerAlphanumericField("jobFunction", dto.jobFunction());
        validateCareerAlphanumericField("industry", dto.industry());
        validateEmployerNameField(dto.employerName());
        validateCareerAlphanumericField("careerAmbitions", dto.careerAmbitions());
        validateEmploymentTypeField(dto.employmentType());
        if (dto.yearsInProfession() != null) {
            int years = dto.yearsInProfession();
            if (years < 0 || years > YEARS_IN_PROFESSION_PLUS) {
                log.warn("Rejected yearsInProfession={} for userId={}", years, user.getId());
                throw new BadRequestException(
                        "yearsInProfession must be between 0 and " + YEARS_IN_PROFESSION_MAX
                                + ", or " + YEARS_IN_PROFESSION_PLUS + " for 15+");
            }
        }

        UserLifeProfile life = ensureLife(user);
        if (dto.employmentStatus() != null) {
            life.setEmploymentStatus(blankToNull(dto.employmentStatus().trim().toUpperCase(Locale.ROOT)));
        }
        life.setJobFunction(trimToNull(dto.jobFunction()));
        life.setIndustry(trimToNull(dto.industry()));
        life.setSeniority(trimToNull(dto.seniority()));
        life.setCompanySize(trimToNull(dto.companySize()));
        life.setWorkArrangement(trimToNull(dto.workArrangement()));
        life.setWorkSchedule(trimToNull(dto.workSchedule()));
        life.setSelfEmploymentCategory(trimToNull(dto.selfEmploymentCategory()));
        life.setYearsInProfession(dto.yearsInProfession());
        life.setCareerSatisfaction(trimToNull(dto.careerSatisfaction()));
        life.setTravelFrequency(trimToNull(dto.travelFrequency()));
        life.setRelocationPossibility(trimToNull(dto.relocationPossibility()));
        life.setCareerAmbitions(trimToNull(dto.careerAmbitions()));
        life.setWorkLifeBalancePref(trimToNull(dto.workLifeBalancePref()));
        life.setEmployerName(trimToNull(dto.employerName()));
        life.setEmploymentType(trimToNull(dto.employmentType()));
        life.setShowEmployerPublicly(Boolean.TRUE.equals(dto.showEmployerPublicly()));
        lifeProfileRepository.save(life);

        if (life.getJobFunction() != null) {
            profile.setOccupation(life.getJobFunction());
        }
        profile.setEmployerNamePubliclyAllowed(Boolean.TRUE.equals(life.getShowEmployerPublicly()));
    }

    private static final Pattern CAREER_TEXT_PATTERN = Pattern.compile("^[\\p{L}][\\p{L} ]{0,499}$");
    private static final Pattern EMPLOYER_NAME_PATTERN = Pattern.compile("^[\\p{L}][\\p{L} .'-]{0,499}$");
    private static final Pattern EMPLOYMENT_TYPE_PATTERN = Pattern.compile("^[\\p{L}\\p{N}][\\p{L}\\p{N} /\\-]{0,79}$");
    /** Driver's license / State ID: exactly 8 alphanumeric characters, no special chars. */
    private static final Pattern STATE_OR_DL_NUMBER = Pattern.compile("^[A-Za-z0-9]{8}$");

    private void validateCareerAlphanumericField(String field, String value) {
        String trimmed = trimToNull(value);
        if (trimmed == null) return;
        if (!CAREER_TEXT_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException(field + " may contain letters and spaces only");
        }
    }

    private void validateEmployerNameField(String value) {
        String trimmed = trimToNull(value);
        if (trimmed == null) return;
        if (trimmed.chars().anyMatch(Character::isDigit)) {
            throw new BadRequestException("employerName cannot contain numbers");
        }
        if (!EMPLOYER_NAME_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException("employerName may contain letters and spaces only");
        }
    }

    private void validateEmploymentTypeField(String value) {
        String trimmed = trimToNull(value);
        if (trimmed == null) return;
        if (!EMPLOYMENT_TYPE_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException("employmentType may contain letters, numbers, spaces, / and - only");
        }
    }

    private void applyFinancial(User user, FinancialDto dto) {
        validateOptionalEnum("incomeRange", dto.incomeRange(), IdentityReferenceEnums.INCOME_RANGES);
        validateOptionalEnum("creditScoreRange", dto.creditScoreRange(), IdentityReferenceEnums.CREDIT_SCORE_RANGES);
        validateOptionalEnum("savingsRange", dto.savingsRange(), IdentityReferenceEnums.SAVINGS_RANGES);
        validateOptionalEnum("housingStatus", dto.housingStatus(), IdentityReferenceEnums.HOUSING_STATUSES);
        validateOptionalEnum("generalDebtRange", dto.generalDebtRange(), IdentityReferenceEnums.DEBT_RANGES);
        validateOptionalEnum("studentLoanRange", dto.studentLoanRange(), IdentityReferenceEnums.DEBT_RANGES);

        UserLifeProfile life = ensureLife(user);
        if (dto.incomeRange() != null) {
            life.setIncomeRange(blankToNull(dto.incomeRange().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.creditScoreRange() != null) {
            life.setCreditScoreRange(blankToNull(dto.creditScoreRange().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.savingsRange() != null) {
            life.setSavingsRange(blankToNull(dto.savingsRange().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.housingStatus() != null) {
            life.setHousingStatus(blankToNull(dto.housingStatus().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.generalDebtRange() != null) {
            life.setGeneralDebtRange(blankToNull(dto.generalDebtRange().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.studentLoanRange() != null) {
            life.setStudentLoanRange(blankToNull(dto.studentLoanRange().trim().toUpperCase(Locale.ROOT)));
        }
        life.setFinancialGoals(trimToNull(dto.financialGoals()));
        life.setSavingsHabits(trimToNull(dto.savingsHabits()));
        life.setSpendingStyle(trimToNull(dto.spendingStyle()));
        life.setBudgetConsciousness(trimToNull(dto.budgetConsciousness()));
        life.setJointFinancePref(trimToNull(dto.jointFinancePref()));
        life.setSeparateFinancePref(trimToNull(dto.separateFinancePref()));
        life.setHouseholdContributionExpectation(trimToNull(dto.householdContributionExpectation()));
        life.setExtendedFamilySupportPref(trimToNull(dto.extendedFamilySupportPref()));
        lifeProfileRepository.save(life);
    }

    private void applySafety(User user, SafetyDto dto) {
        validateOptionalSafety("criminalConviction", dto.criminalConviction());
        validateOptionalSafety("pendingCriminalCases", dto.pendingCriminalCases());
        validateOptionalSafety("protectiveRestrainingOrder", dto.protectiveRestrainingOrder());
        validateOptionalSafety("dvStalkingSexualOffense", dto.dvStalkingSexualOffense());
        validateOptionalSafety("governmentOffenderRegistry", dto.governmentOffenderRegistry());

        UserLifeProfile life = ensureLife(user);
        if (dto.criminalConviction() != null) {
            life.setCriminalConviction(blankToNull(dto.criminalConviction().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.pendingCriminalCases() != null) {
            life.setPendingCriminalCases(blankToNull(dto.pendingCriminalCases().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.protectiveRestrainingOrder() != null) {
            life.setProtectiveRestrainingOrder(
                    blankToNull(dto.protectiveRestrainingOrder().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.dvStalkingSexualOffense() != null) {
            life.setDvStalkingSexualOffense(
                    blankToNull(dto.dvStalkingSexualOffense().trim().toUpperCase(Locale.ROOT)));
        }
        if (dto.governmentOffenderRegistry() != null) {
            life.setGovernmentOffenderRegistry(
                    blankToNull(dto.governmentOffenderRegistry().trim().toUpperCase(Locale.ROOT)));
        }
        life.setSafetyJurisdiction(trimToNull(dto.jurisdiction()));
        validateOptionalApproxYear("safety.approxYear", dto.approxYear(), dateOfBirthFor(user));
        life.setSafetyApproxYear(dto.approxYear());
        life.setSafetyCaseResolved(dto.caseResolved());
        life.setSafetyExplanation(trimToNull(dto.explanation()));
        lifeProfileRepository.save(life);
    }

    private static final int CIVIL_CATEGORIES_MAX_LEN = 255;
    private static final int CIVIL_JURISDICTION_MAX_LEN = 120;
    private static final int CIVIL_EXPLANATION_MAX_LEN = 2000;

    private void applyCivilJudgment(User user, CivilJudgmentDto dto) {
        validateOptionalYesNoPrefer("hasJudgment", dto.hasJudgment());

        UserLifeProfile life = ensureLife(user);
        if (dto.hasJudgment() != null) {
            life.setHasJudgment(blankToNull(dto.hasJudgment().trim().toUpperCase(Locale.ROOT)));
        }
        String categories = trimToNull(dto.categories());
        if (categories != null && categories.length() > CIVIL_CATEGORIES_MAX_LEN) {
            throw new BadRequestException(
                    "civilJudgment.categories must be at most " + CIVIL_CATEGORIES_MAX_LEN + " characters");
        }
        String jurisdiction = trimToNull(dto.jurisdiction());
        if (jurisdiction != null && jurisdiction.length() > CIVIL_JURISDICTION_MAX_LEN) {
            throw new BadRequestException(
                    "civilJudgment.jurisdiction must be at most " + CIVIL_JURISDICTION_MAX_LEN + " characters");
        }
        String explanation = trimToNull(dto.explanation());
        if (explanation != null && explanation.length() > CIVIL_EXPLANATION_MAX_LEN) {
            throw new BadRequestException(
                    "civilJudgment.explanation must be at most " + CIVIL_EXPLANATION_MAX_LEN + " characters");
        }
        life.setCivilCategories(categories);
        life.setCivilJurisdiction(jurisdiction);
        validateOptionalApproxYear("civilJudgment.approxYear", dto.approxYear(), dateOfBirthFor(user));
        life.setCivilApproxYear(dto.approxYear());
        life.setCivilResolved(dto.resolved());
        life.setCivilExplanation(explanation);
        lifeProfileRepository.save(life);
    }

    static final String LEGAL_NAME_LOCKED_MESSAGE =
            "Your first, middle, and last name can only be changed once. Contact support to correct your legal name.";
    static final String PRIMARY_PHONE_LOCKED_MESSAGE =
            "Your primary phone is already set. Change it from Profile > Contact, which requires a verification code sent to your email.";

    /**
     * First/middle/last name may change once per account lifetime (signup values don't count).
     * Null first/last means "not sent" and is not a change; middle is compared as sent.
     */
    private static void applyLegalNameChange(User user, String first, String middle, String last) {
        boolean firstChanged = first != null && !first.equals(trimToNull(user.getFirstName()));
        boolean lastChanged = last != null && !last.equals(trimToNull(user.getLastName()));
        boolean middleChanged = !Objects.equals(middle, trimToNull(user.getMiddleName()));
        if (!firstChanged && !lastChanged && !middleChanged) {
            return;
        }
        if (user.isLegalNameChangeUsed()) {
            throw new BadRequestException(LEGAL_NAME_LOCKED_MESSAGE);
        }
        user.setLegalNameChangeUsed(true);
        user.setLegalNameChangedAt(LocalDateTime.now());
    }

    private void validateAndApply(User user, IdentityBackgroundRequest request, boolean strict) {
        String prefix = normalizeOptional(request.namePrefix());
        String first = trimToNull(request.firstName());
        String middle = trimToNull(request.middleName());
        String last = trimToNull(request.lastName());
        String suffix = normalizeOptional(request.nameSuffix());
        if ("None".equalsIgnoreCase(suffix)) {
            suffix = null;
        }
        String preferred = trimToNull(request.preferredName());

        validateAllowlist("namePrefix", prefix, PREFIXES);
        validateAllowlist("nameSuffix", suffix == null ? "" : suffix, SUFFIXES);
        validateNameField("firstName", first, strict);
        validateNameField("lastName", last, strict);
        if (middle != null) {
            validateNameField("middleName", middle, false);
        }
        if (preferred != null) {
            validateNameField("preferredName", preferred, false);
        }

        // first/last already required via validateNameField(..., strict); only DOB is extra for CONTINUE.
        if (strict && request.dateOfBirth() == null) {
            throw new BadRequestException("Date of birth is required");
        }

        if (request.dateOfBirth() != null) {
            LocalDate dob = request.dateOfBirth();
            if (!dob.isBefore(LocalDate.now())) {
                throw new BadRequestException("Date of birth must be in the past");
            }
            int age = Period.between(dob, LocalDate.now()).getYears();
            if (age < MIN_AGE) {
                throw new UnprocessableEntityException(
                        "You must be at least " + MIN_AGE + " years old to continue");
            }
            if (age > MAX_AGE) {
                throw new BadRequestException(
                        "Date of birth cannot be more than " + MAX_AGE + " years ago");
            }
            user.set18OrOlder(true);
        }

        String pronouns = normalizeOptional(request.pronouns());
        String gender = normalizeOptional(request.gender());
        String visibility = normalizeOptional(request.genderShownToMatches());
        if (visibility.isBlank()) {
            visibility = "MATCHES";
        } else {
            visibility = visibility.toUpperCase(Locale.ROOT);
        }
        validatePronouns(pronouns);
        validateAllowlist("gender", gender, GENDERS);
        validateAllowlist("genderShownToMatches", visibility, GENDER_VISIBILITY);

        String secondaryEmail = trimToNull(request.secondaryEmail());
        if (secondaryEmail != null) {
            secondaryEmail = secondaryEmail.toLowerCase(Locale.ROOT);
        }

        String primaryPhone = optionalUsContactPhone(
                request.primaryPhone(), "Primary contact number", user.getPhoneNumber());
        String secondaryPhone = optionalUsContactPhone(
                request.secondaryPhone(), "Secondary contact number", null);
        String homePhone = optionalPhone(request.homePhone());

        String contactMethod = normalizeOptional(request.preferredContactMethod()).toUpperCase(Locale.ROOT);
        String bestTime = normalizeOptional(request.bestTimeToContact()).toUpperCase(Locale.ROOT);
        validateAllowlist("preferredContactMethod", contactMethod, CONTACT_METHODS);
        validateAllowlist("bestTimeToContact", bestTime, BEST_TIMES);

        applyLegalNameChange(user, first, middle, last);
        user.setNamePrefix(blankToNull(prefix));
        if (first != null) {
            user.setFirstName(first);
        }
        user.setMiddleName(middle);
        if (last != null) {
            user.setLastName(last);
        }
        user.setNameSuffix(suffix);
        user.setPreferredName(preferred);
        user.setSecondaryEmail(secondaryEmail);
        if (primaryPhone != null
                && !PhoneNumberNormalizer.sameNumber(primaryPhone, user.getPhoneNumber(), defaultCountryCode)) {
            if (PhoneNumberNormalizer.isEstablished(user.getPhoneNumber())) {
                throw new BadRequestException(PRIMARY_PHONE_LOCKED_MESSAGE);
            }
            if (!allowSharedPhoneNumbers && phoneNumberExistsForOtherUser(primaryPhone, user.getId())) {
                throw new BadRequestException("This phone number is already registered to another account");
            }
            user.setPhoneNumber(primaryPhone);
            user.setPhoneVerified(false);
        }
        user.setSecondaryPhone(secondaryPhone);
        user.setHomePhone(homePhone);
        user.setPreferredContactMethod(blankToNull(contactMethod));
        user.setBestTimeToContact(blankToNull(bestTime));
    }

    private void applyProfileFields(UserProfile profile, IdentityBackgroundRequest request, boolean strict) {
        // CONTINUE already requires DOB in validateAndApply; SAVE_LATER only updates when a value is sent.
        if (request.dateOfBirth() != null) {
            profile.setDateOfBirth(request.dateOfBirth());
        }
        String pronouns = trimToNull(request.pronouns());
        String gender = trimToNull(request.gender());
        String visibility = trimToNull(request.genderShownToMatches());
        if (visibility != null) {
            visibility = visibility.toUpperCase(Locale.ROOT);
        } else if (profile.getGenderShownToMatches() == null) {
            visibility = "MATCHES";
        }
        profile.setPronouns(pronouns);
        if (gender != null || request.gender() != null) {
            profile.setGender(gender);
        }
        if (visibility != null) {
            profile.setGenderShownToMatches(visibility);
        }
    }

    private boolean phoneNumberExistsForOtherUser(String raw, Long userId) {
        return PhoneNumberNormalizer.lookupKeys(raw, defaultCountryCode).stream()
                .anyMatch(key -> userRepository.existsByPhoneNumberAndIdNot(key, userId));
    }

    private String optionalPhone(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return PhoneNumberNormalizer.toStorageFormat(trimmed, defaultCountryCode);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(ex.getMessage());
        }
    }

    static final String US_COUNTRY_CODE = "+1";

    /**
     * Primary and secondary contact numbers must be US numbers (+1 and exactly 10 digits).
     * A bare 10-digit number is read as US. {@code lockedCurrent} is the member's already-saved primary
     * number: sending it back unchanged is allowed so legacy non-US members can still save the form
     * (changing it is blocked separately by {@link #PRIMARY_PHONE_LOCKED_MESSAGE}).
     */
    private String optionalUsContactPhone(String raw, String label, String lockedCurrent) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        PhoneNumberNormalizer.PhoneParts parts;
        try {
            parts = PhoneNumberNormalizer.parse(trimmed, US_COUNTRY_CODE);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(label + " must be a US phone number (+1 followed by 10 digits).");
        }
        String stored = parts.countryCode() + "-" + parts.national();
        if (!US_COUNTRY_CODE.equals(parts.countryCode())) {
            if (lockedCurrent != null
                    && PhoneNumberNormalizer.sameNumber(stored, lockedCurrent, defaultCountryCode)) {
                return stored;
            }
            throw new BadRequestException(label + " must be a US phone number (+1 followed by 10 digits).");
        }
        return stored;
    }

    /**
     * Accepts the fixed pronoun list, the Self-describe sentinel (legacy rows), or free-text pronouns
     * entered after choosing Self-describe in the UI.
     */
    private void validatePronouns(String pronouns) {
        if (pronouns == null || pronouns.isBlank() || PRONOUNS.contains(pronouns)) {
            return;
        }
        if (pronouns.length() > 40 || !CUSTOM_PRONOUN_PATTERN.matcher(pronouns).matches()) {
            throw new BadRequestException("Unsupported value for pronouns");
        }
    }

    private void validateNameField(String field, String value, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw new BadRequestException(field + " is required");
            }
            return;
        }
        String trimmed = value.trim();
        if (trimmed.length() > 60) {
            throw new BadRequestException(field + " exceeds maximum length");
        }
        if (!NAME_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException(field + " contains invalid characters");
        }
    }

    private void validateAllowlist(String field, String value, Set<String> allowed) {
        if (!allowed.contains(value) && !allowed.contains(value.trim())) {
            boolean ok = allowed.stream().anyMatch(a -> a.equalsIgnoreCase(value));
            if (!ok) {
                throw new BadRequestException("Unsupported value for " + field);
            }
        }
    }

    private void validateAllowlistEnum(String field, String value, List<String> allowed) {
        boolean ok = allowed.stream().anyMatch(a -> a.equalsIgnoreCase(value));
        if (!ok) {
            throw new BadRequestException("Unsupported value for " + field);
        }
    }

    private void validateOptionalEnum(String field, String value, List<String> allowed) {
        if (value == null || value.isBlank()) {
            return;
        }
        validateAllowlistEnum(field, value.trim().toUpperCase(Locale.ROOT), allowed);
    }

    private void validateOptionalYesNoPrefer(String field, String value) {
        validateOptionalEnum(field, value, IdentityReferenceEnums.YES_NO_PREFER);
    }

    private void validateOptionalSafety(String field, String value) {
        validateOptionalEnum(field, value, IdentityReferenceEnums.SAFETY_ANSWERS);
    }

    private LocalDate dateOfBirthFor(User user) {
        if (user == null || user.getId() == null) {
            return null;
        }
        UserProfile attached = user.getProfile();
        if (attached != null && attached.getDateOfBirth() != null) {
            return attached.getDateOfBirth();
        }
        return profileRepository.findByUserId(user.getId())
                .map(UserProfile::getDateOfBirth)
                .orElse(null);
    }

    private void validateOptionalApproxYear(String field, Integer year, LocalDate dateOfBirth) {
        if (year == null) {
            return;
        }
        int currentYear = java.time.Year.now().getValue();
        int minYear = currentYear - MAX_AGE;
        if (dateOfBirth != null) {
            minYear = Math.max(minYear, dateOfBirth.getYear());
        }
        if (year < minYear || year > currentYear) {
            throw new BadRequestException(field + " must be between " + minYear + " and " + currentYear);
        }
    }

    private void validateMonth(String field, Integer month) {
        if (month == null) {
            return;
        }
        if (month < 1 || month > 12) {
            throw new BadRequestException(field + " must be between 1 and 12");
        }
    }

    private void validateYearRange(String label, Integer fromMonth, Integer fromYear, Integer toMonth, Integer toYear) {
        if (fromYear == null || toYear == null) {
            return;
        }
        int from = fromYear * 12 + (fromMonth == null ? 1 : fromMonth);
        int to = toYear * 12 + (toMonth == null ? 12 : toMonth);
        if (to < from) {
            throw new BadRequestException(label + " to date must be on or after from date");
        }
    }

    private static final Pattern US_ZIP_PATTERN = Pattern.compile("^[0-9]{5}(-[0-9]{4})?$");

    private void validatePostalCode(String countryCode, String postalCode) {
        if (countryCode == null || postalCode == null) {
            return;
        }
        if ("US".equalsIgnoreCase(countryCode)) {
            if (!US_ZIP_PATTERN.matcher(postalCode).matches()) {
                throw new BadRequestException(
                        "Invalid zip code. Use 5 digits or 5 digits-4 digits (e.g. 12345 or 12345-6789)");
            }
            return;
        }
        RefCountry country = refCountryRepository.findById(countryCode)
                .orElseThrow(() -> new BadRequestException("Unsupported countryCode: " + countryCode));
        String regex = country.getPostalRegex();
        if (regex != null && !regex.isBlank() && !Pattern.compile(regex).matcher(postalCode).matches()) {
            throw new BadRequestException("Invalid zip code for country " + countryCode);
        }
    }

    private String normalizeCountryCode(String code) {
        String trimmed = trimToNull(code);
        if (trimmed == null) {
            return null;
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    private String resolveCountryName(String countryCode) {
        if (countryCode == null) {
            return null;
        }
        return refCountryRepository.findById(countryCode)
                .map(RefCountry::getName)
                .orElse(countryCode);
    }

    private String buildPrivateAddressSummary(UserIdentityBackground background) {
        return Stream.of(
                        background.getLine1(),
                        background.getCity(),
                        background.getStateRegion(),
                        background.getPostalCode(),
                        background.getCountryCode()
                )
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.joining(", "));
    }

    private Integer calculateResidenceDurationMonths(Integer month, Integer year) {
        if (month == null || year == null) {
            return null;
        }
        if (month < 1 || month > 12) {
            return null;
        }
        LocalDate moveIn = LocalDate.of(year, month, 1);
        LocalDate now = LocalDate.now().withDayOfMonth(1);
        if (moveIn.isAfter(now)) {
            return 0;
        }
        return (int) ChronoUnit.MONTHS.between(moveIn, now);
    }

    private void writeAudit(User user, String eventType, String entityRef) {
        writeAudit(user, user, eventType, entityRef);
    }

    private void writeAudit(User subject, User actor, String eventType, String entityRef) {
        UserIdentityCompliance compliance = ensureCompliance(subject);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventType", eventType);
        event.put("entityRef", entityRef);
        event.put("actorUserId", actor == null ? null : actor.getId());
        event.put("createdAt", LocalDateTime.now().toString());
        appendJsonArray(compliance, "auditEvents", compliance.getAuditEvents(), event, MAX_AUDIT_EVENTS);
        complianceRepository.save(compliance);
    }

    private void appendDocumentMeta(UserIdentityCompliance compliance, UserIdentityComplianceBlob saved) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("id", saved.getId());
        meta.put("docPurpose", saved.getDocPurpose());
        meta.put("contentType", saved.getContentType());
        meta.put("fileSizeKb", saved.getFileSizeKb());
        meta.put("createdAt", saved.getCreatedAt() == null
                ? LocalDateTime.now().toString()
                : saved.getCreatedAt().toString());
        appendJsonArray(compliance, "documentsMeta", compliance.getDocumentsMeta(), meta, MAX_DOCUMENT_META);
    }

    private void appendJsonArray(
            UserIdentityCompliance compliance,
            String field,
            String existingJson,
            Map<String, Object> entry,
            int maxSize
    ) {
        List<Map<String, Object>> list = readMapList(existingJson);
        list.add(entry);
        if (list.size() > maxSize) {
            list = new ArrayList<>(list.subList(list.size() - maxSize, list.size()));
        }
        String json = writeJson(list);
        if ("consents".equals(field)) {
            compliance.setConsents(json);
        } else if ("auditEvents".equals(field)) {
            compliance.setAuditEvents(json);
        } else if ("documentsMeta".equals(field)) {
            compliance.setDocumentsMeta(json);
        }
    }

    private UserProfile ensureProfile(User user) {
        return profileRepository.findByUserId(user.getId()).orElseGet(() -> {
            UserProfile p = new UserProfile();
            p.setUser(user);
            p.setGenderShownToMatches("MATCHES");
            return profileRepository.save(p);
        });
    }

    private IdentityBackgroundResponse toResponse(User user, UserProfile profile) {
        Integer age = null;
        if (profile.getDateOfBirth() != null) {
            age = Period.between(profile.getDateOfBirth(), LocalDate.now()).getYears();
        }
        String preferred = user.getPreferredName();
        String displayName = (preferred != null && !preferred.isBlank())
                ? preferred.trim()
                : user.getFirstName();
        boolean complete = OnboardingSteps.isIdentityPage1Complete(
                profile.getOnboardingStep(),
                profile.getIdentityPage1CompletedAt());

        Optional<UserIdentityBackground> backgroundOpt = backgroundRepository.findByUserId(user.getId());
        CurrentResidenceDto residenceDto = backgroundOpt
                .filter(this::hasResidenceData)
                .map(this::toResidenceDto)
                .orElse(null);
        List<PreviousAddressDto> previous = backgroundOpt
                .map(bg -> toPreviousAddressDtos(bg.getPreviousAddresses()))
                .orElse(List.of());
        NationalityDto nationality = backgroundOpt
                .filter(this::hasNationalityData)
                .map(this::toNationalityDto)
                .orElse(null);
        ImmigrationDto immigration = backgroundOpt
                .filter(this::hasImmigrationData)
                .map(this::toImmigrationDto)
                .orElse(null);

        Optional<UserLifeProfile> lifeOpt = lifeProfileRepository.findByUserId(user.getId());
        RelationshipDto relationship = lifeOpt
                .filter(this::hasRelationshipData)
                .map(this::toRelationshipDto)
                .orElse(null);
        FamilyDto family = lifeOpt
                .filter(this::hasFamilyData)
                .map(this::toFamilyDto)
                .orElse(null);
        CareerDto career = lifeOpt
                .filter(this::hasCareerData)
                .map(this::toCareerDto)
                .orElse(null);
        FinancialDto financial = lifeOpt
                .filter(this::hasFinancialData)
                .map(this::toFinancialDto)
                .orElse(null);
        SafetyDto safety = lifeOpt
                .filter(this::hasSafetyData)
                .map(this::toSafetyDto)
                .orElse(null);
        CivilJudgmentDto civilJudgment = lifeOpt
                .filter(this::hasCivilData)
                .map(this::toCivilJudgmentDto)
                .orElse(null);

        List<EducationDto> educations = profile.getEducations() == null ? List.of() : profile.getEducations().stream()
                .map(this::toEducationDto)
                .toList();

        Optional<UserIdentityCompliance> complianceOpt = complianceRepository.findByUserId(user.getId());
        VerificationSummaryDto verificationSummary = complianceOpt
                .map(v -> new VerificationSummaryDto(
                        v.getProvider(),
                        v.getSessionId(),
                        v.getOverallStatus(),
                        v.getNameStatus(),
                        v.getAgeStatus(),
                        v.getPhotoStatus(),
                        Boolean.TRUE.equals(profile.getShowVerificationBadge()),
                        maskSsn(v.getSsn()),
                        v.getIdFrontBlobId(),
                        v.getIdBackBlobId(),
                        v.getIdDocumentType(),
                        v.getIdDocumentNumber()
                ))
                .orElse(null);
        BackgroundConsentDto backgroundConsent = complianceOpt
                .flatMap(c -> latestAcceptedConsent(c.getConsents()))
                .orElse(null);

        return new IdentityBackgroundResponse(
                user.getNamePrefix(),
                user.getFirstName(),
                user.getMiddleName(),
                user.getLastName(),
                user.getNameSuffix(),
                user.getPreferredName(),
                displayName,
                profile.getDateOfBirth(),
                age,
                profile.getPronouns(),
                profile.getGender(),
                profile.getGenderShownToMatches() == null ? "MATCHES" : profile.getGenderShownToMatches(),
                user.getEmail(),
                user.isEmailVerified(),
                user.getSecondaryEmail(),
                user.getPhoneNumber(),
                user.isPhoneVerified(),
                user.getSecondaryPhone(),
                user.getHomePhone(),
                user.getPreferredContactMethod(),
                user.getBestTimeToContact(),
                profile.getOnboardingStep(),
                complete,
                residenceDto,
                previous,
                nationality,
                immigration,
                relationship,
                family,
                educations,
                career,
                financial,
                safety,
                civilJudgment,
                verificationSummary,
                backgroundConsent,
                profile.getIncomeRangeSharePreference(),
                profile.getLocationCity(),
                profile.getLocationCountry(),
                user.isLegalNameChangeUsed(),
                user.getLegalNameChangedAt()
        );
    }

    private boolean hasResidenceData(UserIdentityBackground bg) {
        return trimToNull(bg.getLine1()) != null
                || trimToNull(bg.getCity()) != null
                || trimToNull(bg.getStateRegion()) != null
                || trimToNull(bg.getPostalCode()) != null
                || trimToNull(bg.getCountryCode()) != null
                || trimToNull(bg.getResidenceType()) != null
                || bg.getMoveInMonth() != null
                || bg.getMoveInYear() != null
                || trimToNull(bg.getWillingToRelocate()) != null
                || bg.getEventTravelRadiusMiles() != null
                || !readPreferredFutureLocations(bg.getPreferredRelocateLocations()).isEmpty();
    }

    private boolean hasNationalityData(UserIdentityBackground bg) {
        return trimToNull(bg.getCountryOfBirth()) != null
                || trimToNull(bg.getPrimaryNationality()) != null
                || trimToNull(bg.getCountryOfCitizenship()) != null
                || !readStringList(bg.getAdditionalNationalities()).isEmpty()
                || !readMapList(bg.getLanguages()).isEmpty();
    }

    private boolean hasImmigrationData(UserIdentityBackground bg) {
        return trimToNull(bg.getCurrentCountryOfResidence()) != null
                || trimToNull(bg.getResidencyCategory()) != null
                || trimToNull(bg.getInternationalRelocationPref()) != null
                || trimToNull(bg.getFutureSponsorshipRequired()) != null
                || trimToNull(bg.getOpenToPartnerAbroad()) != null
                || !readStringList(bg.getPreferredFutureCountries()).isEmpty();
    }

    private boolean hasRelationshipData(UserLifeProfile life) {
        return trimToNull(life.getMaritalStatus()) != null
                || life.getPreviousMarriagesCount() != null
                || life.getDivorcesCount() != null
                || life.getAnnulmentsCount() != null
                || life.getCurrentlySeparated() != null
                || life.getDivorceFinalized() != null
                || life.getMostRecentDivorceYear() != null
                || trimToNull(life.getCoParenting()) != null
                || trimToNull(life.getUnresolvedCommitments()) != null
                || trimToNull(life.getRelationshipModelPref()) != null;
    }

    private boolean hasFamilyData(UserLifeProfile life) {
        return trimToNull(life.getHasChildren()) != null
                || life.getChildrenCount() != null
                || trimToNull(life.getChildrenLiveWithUser()) != null
                || trimToNull(life.getCustodyArrangement()) != null
                || trimToNull(life.getFutureChildrenPref()) != null
                || trimToNull(life.getOpenToPartnerWithChildren()) != null
                || life.getPreferredFutureChildrenCount() != null
                || trimToNull(life.getAdoptionPref()) != null
                || trimToNull(life.getFosterPref()) != null
                || trimToNull(life.getElderCare()) != null
                || trimToNull(life.getOtherDependents()) != null
                || trimToNull(life.getPetsInfo()) != null
                || !readStringList(life.getChildAgeRanges()).isEmpty();
    }

    private boolean hasCareerData(UserLifeProfile life) {
        return trimToNull(life.getEmploymentStatus()) != null
                || trimToNull(life.getJobFunction()) != null
                || trimToNull(life.getIndustry()) != null
                || trimToNull(life.getSeniority()) != null
                || trimToNull(life.getCompanySize()) != null
                || trimToNull(life.getWorkArrangement()) != null
                || trimToNull(life.getWorkSchedule()) != null
                || trimToNull(life.getSelfEmploymentCategory()) != null
                || life.getYearsInProfession() != null
                || trimToNull(life.getCareerSatisfaction()) != null
                || trimToNull(life.getTravelFrequency()) != null
                || trimToNull(life.getRelocationPossibility()) != null
                || trimToNull(life.getCareerAmbitions()) != null
                || trimToNull(life.getWorkLifeBalancePref()) != null
                || trimToNull(life.getEmployerName()) != null
                || Boolean.TRUE.equals(life.getShowEmployerPublicly());
    }

    private boolean hasFinancialData(UserLifeProfile life) {
        return trimToNull(life.getIncomeRange()) != null
                || trimToNull(life.getCreditScoreRange()) != null
                || trimToNull(life.getSavingsRange()) != null
                || trimToNull(life.getHousingStatus()) != null
                || trimToNull(life.getGeneralDebtRange()) != null
                || trimToNull(life.getStudentLoanRange()) != null
                || trimToNull(life.getFinancialGoals()) != null
                || trimToNull(life.getSavingsHabits()) != null
                || trimToNull(life.getSpendingStyle()) != null
                || trimToNull(life.getBudgetConsciousness()) != null
                || trimToNull(life.getJointFinancePref()) != null
                || trimToNull(life.getSeparateFinancePref()) != null
                || trimToNull(life.getHouseholdContributionExpectation()) != null
                || trimToNull(life.getExtendedFamilySupportPref()) != null;
    }

    private boolean hasSafetyData(UserLifeProfile life) {
        return trimToNull(life.getCriminalConviction()) != null
                || trimToNull(life.getPendingCriminalCases()) != null
                || trimToNull(life.getProtectiveRestrainingOrder()) != null
                || trimToNull(life.getDvStalkingSexualOffense()) != null
                || trimToNull(life.getGovernmentOffenderRegistry()) != null
                || trimToNull(life.getSafetyJurisdiction()) != null
                || life.getSafetyApproxYear() != null
                || life.getSafetyCaseResolved() != null
                || trimToNull(life.getSafetyExplanation()) != null;
    }

    private boolean hasCivilData(UserLifeProfile life) {
        return trimToNull(life.getHasJudgment()) != null
                || trimToNull(life.getCivilCategories()) != null
                || trimToNull(life.getCivilJurisdiction()) != null
                || life.getCivilApproxYear() != null
                || life.getCivilResolved() != null
                || trimToNull(life.getCivilExplanation()) != null;
    }

    private CurrentResidenceDto toResidenceDto(UserIdentityBackground r) {
        return new CurrentResidenceDto(
                r.getLine1(),
                r.getLine2(),
                r.getUnit(),
                r.getCity(),
                r.getStateRegion(),
                r.getPostalCode(),
                r.getCountryCode(),
                r.getResidenceType(),
                r.getMoveInMonth(),
                r.getMoveInYear(),
                calculateResidenceDurationMonths(r.getMoveInMonth(), r.getMoveInYear()),
                r.getWillingToRelocate(),
                r.getEventTravelRadiusMiles(),
                readPreferredFutureLocations(r.getPreferredRelocateLocations())
        );
    }

    private List<PreferredFutureLocationDto> readPreferredFutureLocations(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            if (!root.isArray()) {
                return List.of();
            }
            List<PreferredFutureLocationDto> structured = new ArrayList<>();
            List<String> legacyCities = new ArrayList<>();
            for (JsonNode node : root) {
                if (node.isTextual()) {
                    String city = trimToNull(node.asText());
                    if (city != null) {
                        legacyCities.add(city);
                    }
                } else if (node.isObject()) {
                    String state = trimToNull(node.path("state").asText(null));
                    List<String> cities = new ArrayList<>();
                    JsonNode citiesNode = node.get("cities");
                    if (citiesNode != null && citiesNode.isArray()) {
                        for (JsonNode cityNode : citiesNode) {
                            String city = trimToNull(cityNode.asText(null));
                            if (city != null) {
                                cities.add(city);
                            }
                        }
                    }
                    if (state != null || !cities.isEmpty()) {
                        structured.add(new PreferredFutureLocationDto(state, cities));
                    }
                }
            }
            if (!structured.isEmpty()) {
                return structured;
            }
            if (!legacyCities.isEmpty()) {
                return List.of(new PreferredFutureLocationDto(null, legacyCities));
            }
        } catch (IOException ex) {
            return List.of();
        }
        return List.of();
    }

    private List<PreviousAddressDto> toPreviousAddressDtos(String json) {
        List<Map<String, Object>> rows = readMapList(json);
        List<PreviousAddressDto> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            result.add(new PreviousAddressDto(
                    asLong(row.get("id")),
                    asString(row.get("line1")),
                    asString(row.get("line2")),
                    asString(row.get("unit")),
                    asString(row.get("city")),
                    asString(row.get("stateRegion")),
                    asString(row.get("countryCode")),
                    asString(row.get("postalCode")),
                    asString(row.get("residenceType")),
                    asInteger(row.get("fromMonth")),
                    asInteger(row.get("fromYear")),
                    asInteger(row.get("toMonth")),
                    asInteger(row.get("toYear")),
                    asString(row.get("reasonForMoving"))
            ));
        }
        return result;
    }

    private NationalityDto toNationalityDto(UserIdentityBackground n) {
        List<LanguageDto> languages = readMapList(n.getLanguages()).stream()
                .map(l -> new LanguageDto(asString(l.get("languageCode")), asString(l.get("proficiency"))))
                .toList();
        return new NationalityDto(
                n.getCountryOfBirth(),
                n.getPrimaryNationality(),
                n.getCountryOfCitizenship(),
                readStringList(n.getAdditionalNationalities()),
                languages
        );
    }

    private ImmigrationDto toImmigrationDto(UserIdentityBackground i) {
        return new ImmigrationDto(
                i.getCurrentCountryOfResidence(),
                i.getResidencyCategory(),
                i.getInternationalRelocationPref(),
                i.getFutureSponsorshipRequired(),
                i.getOpenToPartnerAbroad(),
                readStringList(i.getPreferredFutureCountries())
        );
    }

    private RelationshipDto toRelationshipDto(UserLifeProfile r) {
        return new RelationshipDto(
                r.getMaritalStatus(),
                r.getPreviousMarriagesCount(),
                r.getDivorcesCount(),
                r.getAnnulmentsCount(),
                r.getCurrentlySeparated(),
                r.getDivorceFinalized(),
                r.getMostRecentDivorceYear(),
                r.getCoParenting(),
                r.getUnresolvedCommitments(),
                r.getRelationshipModelPref()
        );
    }

    private FamilyDto toFamilyDto(UserLifeProfile f) {
        return new FamilyDto(
                f.getHasChildren(),
                f.getChildrenCount(),
                readStringList(f.getChildAgeRanges()),
                f.getChildrenLiveWithUser(),
                f.getCustodyArrangement(),
                f.getFutureChildrenPref(),
                f.getOpenToPartnerWithChildren(),
                f.getPreferredFutureChildrenCount(),
                f.getAdoptionPref(),
                f.getFosterPref(),
                f.getElderCare(),
                f.getOtherDependents(),
                f.getPetsInfo()
        );
    }

    private EducationDto toEducationDto(Education e) {
        return new EducationDto(
                e.getId(),
                e.getEducationLevel(),
                e.getDegree(),
                e.getFieldOfStudy(),
                e.getInstitution(),
                e.getCity(),
                e.getCountryCode(),
                e.getStartMonth(),
                e.getStartYear(),
                e.getGraduationMonth(),
                e.getEndYear(),
                e.getCurrentlyStudying(),
                e.getHonors(),
                e.getShowInstitutionPublicly(),
                e.getVerificationDocumentId()
        );
    }

    private CareerDto toCareerDto(UserLifeProfile c) {
        return new CareerDto(
                c.getEmploymentStatus(),
                c.getJobFunction(),
                c.getIndustry(),
                c.getSeniority(),
                c.getCompanySize(),
                c.getWorkArrangement(),
                c.getWorkSchedule(),
                c.getSelfEmploymentCategory(),
                c.getYearsInProfession(),
                c.getCareerSatisfaction(),
                c.getTravelFrequency(),
                c.getRelocationPossibility(),
                c.getCareerAmbitions(),
                c.getWorkLifeBalancePref(),
                c.getEmployerName(),
                c.getShowEmployerPublicly(),
                c.getEmploymentType()
        );
    }

    private FinancialDto toFinancialDto(UserLifeProfile f) {
        return new FinancialDto(
                f.getIncomeRange(),
                f.getCreditScoreRange(),
                f.getSavingsRange(),
                f.getHousingStatus(),
                f.getGeneralDebtRange(),
                f.getStudentLoanRange(),
                f.getFinancialGoals(),
                f.getSavingsHabits(),
                f.getSpendingStyle(),
                f.getBudgetConsciousness(),
                f.getJointFinancePref(),
                f.getSeparateFinancePref(),
                f.getHouseholdContributionExpectation(),
                f.getExtendedFamilySupportPref()
        );
    }

    private SafetyDto toSafetyDto(UserLifeProfile s) {
        return new SafetyDto(
                s.getCriminalConviction(),
                s.getPendingCriminalCases(),
                s.getProtectiveRestrainingOrder(),
                s.getDvStalkingSexualOffense(),
                s.getGovernmentOffenderRegistry(),
                s.getSafetyJurisdiction(),
                s.getSafetyApproxYear(),
                s.getSafetyCaseResolved(),
                s.getSafetyExplanation()
        );
    }

    private CivilJudgmentDto toCivilJudgmentDto(UserLifeProfile c) {
        return new CivilJudgmentDto(
                c.getHasJudgment(),
                c.getCivilCategories(),
                c.getCivilJurisdiction(),
                c.getCivilApproxYear(),
                c.getCivilResolved(),
                c.getCivilExplanation()
        );
    }

    private Optional<BackgroundConsentDto> latestAcceptedConsent(String consentsJson) {
        return readConsentList(consentsJson).stream()
                .filter(c -> Boolean.TRUE.equals(asBoolean(c.get("accepted")))
                        && OnboardingSteps.BACKGROUND_CONSENT_DOCUMENT_VERSION
                        .equals(asString(c.get("documentVersion"))))
                .max(Comparator.comparing(
                        c -> asString(c.get("acceptedAt")),
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(c -> new BackgroundConsentDto(
                        true,
                        asString(c.get("documentVersion")),
                        asString(c.get("acceptedAt"))
                ));
    }

    private List<Map<String, Object>> readConsentList(String json) {
        return readMapList(json);
    }

    private List<Map<String, Object>> readMapList(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<Map<String, Object>> list = objectMapper.readValue(json, new TypeReference<>() {});
            return list == null ? new ArrayList<>() : new ArrayList<>(list);
        } catch (IOException ex) {
            return new ArrayList<>();
        }
    }

    private List<String> readStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<>() {});
            return list == null ? List.of() : list;
        } catch (IOException ex) {
            return List.of();
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (IOException ex) {
            throw new BadRequestException("Unable to serialize identity JSON");
        }
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }

    private static Boolean asBoolean(Object value) {
        if (value == null) return null;
        if (value instanceof Boolean b) return b;
        return Boolean.parseBoolean(value.toString());
    }

    private static Integer asInteger(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Long asLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }

    private static String normalizeOptional(String value) {
        return value == null ? "" : value.trim();
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    private static String normalizeFingerprintPart(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static boolean addressHasIdentity(String line1, String city, String stateRegion, String postalCode) {
        return trimStatic(line1) != null
                || trimStatic(city) != null
                || trimStatic(stateRegion) != null
                || trimStatic(postalCode) != null;
    }

    private static String addressFingerprint(
            String line1,
            String line2,
            String unit,
            String city,
            String stateRegion,
            String postalCode,
            String countryCode
    ) {
        return String.join("|",
                normalizeFingerprintPart(line1),
                normalizeFingerprintPart(line2),
                normalizeFingerprintPart(unit),
                normalizeFingerprintPart(city),
                normalizeFingerprintPart(stateRegion),
                normalizeFingerprintPart(postalCode),
                normalizeFingerprintPart(countryCode));
    }

    private static String educationFingerprint(EducationDto dto, String institution) {
        String graduationKey = Boolean.TRUE.equals(dto.currentlyStudying())
                ? "current"
                : normalizeFingerprintPart(dto.graduationYear() == null ? "" : String.valueOf(dto.graduationYear()));
        return String.join("|",
                normalizeFingerprintPart(dto.educationLevel()),
                normalizeFingerprintPart(institution),
                normalizeFingerprintPart(dto.degree()),
                normalizeFingerprintPart(dto.fieldOfStudy()),
                normalizeFingerprintPart(dto.startYear() == null ? "" : String.valueOf(dto.startYear())),
                graduationKey);
    }

    private static String trimStatic(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
