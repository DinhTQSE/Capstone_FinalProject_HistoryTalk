package com.historytalk.service.map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.historytalk.dto.map.CreateMapPinRequest;
import com.historytalk.dto.map.MapPinResponse;
import com.historytalk.dto.map.UpdateMapPinRequest;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.map.MapPin;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.MapPinRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.security.ContentAccessPolicy;
import com.historytalk.entity.enums.ContentScope;
import com.historytalk.entity.school.School;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MapPinServiceImplTest {

    @Mock
    private MapPinRepository mapPinRepository;

    @Mock
    private HistoricalContextRepository contextRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ContentAccessPolicy contentAccessPolicy;

    @InjectMocks
    private MapPinServiceImpl mapPinService;

    @Test
    void createPin_savesPinWithoutGeoJson() {
        UUID ctxUuid = UUID.randomUUID();
        UUID callerUuid = UUID.randomUUID();
        HistoricalContext context = HistoricalContext.builder().contextId(ctxUuid).isPublished(true).build();
        User creator = User.builder().uid(callerUuid).build();
        when(contextRepository.findById(ctxUuid)).thenReturn(Optional.of(context));
        when(userRepository.findById(callerUuid)).thenReturn(Optional.of(creator));
        when(mapPinRepository.save(any(MapPin.class))).thenAnswer(inv -> {
            MapPin p = inv.getArgument(0);
            p.setPinId(UUID.randomUUID());
            return p;
        });

        CreateMapPinRequest request = new CreateMapPinRequest();
        request.setLabel(" Dien Bien Phu ");
        request.setLatitude(21.38);
        request.setLongitude(103.02);
        request.setPinYear(1954);

        MapPinResponse response = mapPinService.createPin(
                ctxUuid.toString(), request, callerUuid.toString(), "CONTENT_ADMIN");

        verify(mapPinRepository, times(1)).save(any(MapPin.class));
        assertThat(response.getPinOwnerType()).isEqualTo("ADMIN");
        assertThat(response.getLabel()).isEqualTo("Dien Bien Phu");
        assertThat(response.getLatitude()).isEqualTo(21.38);
        assertThat(response.getContextId()).isEqualTo(ctxUuid.toString());
    }

    @Test
    void jsonDoesNotExposePathGeoJson() throws Exception {
        MapPinResponse response = MapPinResponse.builder()
                .pinId(UUID.randomUUID().toString())
                .label("pin")
                .build();

        String json = new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(response);

        assertThat(json).doesNotContain("pathGeoJson");
    }

    @Test
    void jsonDoesNotExposePinType() throws Exception {
        MapPinResponse response = MapPinResponse.builder()
                .pinId(UUID.randomUUID().toString())
                .label("pin")
                .build();

        String json = new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(response);

        assertThat(json).doesNotContain("pinType");
    }

    @Test
    void updatePin_regularUserOnUnpublishedContext_throwsNotFound() {
        UUID callerUuid = UUID.randomUUID();
        HistoricalContext context = context(false, null);
        MapPin pin = pin(context, callerUuid, "USER");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));

        UpdateMapPinRequest request = new UpdateMapPinRequest();
        request.setLabel("New");
        String ctxId = context.getContextId().toString();

        assertThatThrownBy(() -> mapPinService.updatePin(
                ctxId, pin.getPinId().toString(), request, callerUuid.toString(), "CUSTOMER"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Không tìm thấy bối cảnh lịch sử với ID: " + ctxId);
        verify(mapPinRepository, never()).save(any());
    }

    @Test
    void deletePin_regularUserOnSoftDeletedContext_throwsNotFound() {
        UUID callerUuid = UUID.randomUUID();
        HistoricalContext context = context(true, LocalDateTime.now(ZoneOffset.UTC));
        MapPin pin = pin(context, callerUuid, "USER");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));

        assertThatThrownBy(() -> mapPinService.deletePin(
                context.getContextId().toString(), pin.getPinId().toString(),
                callerUuid.toString(), "SCHOOL_STUDENT"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(mapPinRepository, never()).delete(any());
    }

    @Test
    void deletePin_regularUserOnPublishedContext_deletesOwnPin() {
        UUID callerUuid = UUID.randomUUID();
        HistoricalContext context = context(true, null);
        MapPin pin = pin(context, callerUuid, "USER");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));

        mapPinService.deletePin(context.getContextId().toString(), pin.getPinId().toString(),
                callerUuid.toString(), "CUSTOMER");

        verify(mapPinRepository).delete(pin);
    }

    @Test
    void updatePin_contentAdminOnUnpublishedContext_updatesAdminPin() {
        UUID callerUuid = UUID.randomUUID();
        HistoricalContext context = context(false, null);
        MapPin pin = pin(context, callerUuid, "ADMIN");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));
        when(mapPinRepository.save(any(MapPin.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateMapPinRequest request = new UpdateMapPinRequest();
        request.setLabel("New");

        MapPinResponse response = mapPinService.updatePin(context.getContextId().toString(),
                pin.getPinId().toString(), request, callerUuid.toString(), "CONTENT_ADMIN");

        assertThat(response.getLabel()).isEqualTo("New");
    }

    // ── Publish rule (2026-11-30): unpublished blocks CUSTOMER / SCHOOL_STUDENT, not TEACHER ──

    @Test
    void getPins_teacherOnUnpublishedContext_returnsPins() {
        UUID callerUuid = UUID.randomUUID();
        HistoricalContext context = context(false, null);
        when(contextRepository.findById(context.getContextId())).thenReturn(Optional.of(context));
        when(mapPinRepository.findVisiblePinsForUser(context.getContextId(), null, callerUuid))
                .thenReturn(List.of(pin(context, callerUuid, "USER")));

        List<MapPinResponse> pins = mapPinService.getPins(
                context.getContextId().toString(), null, callerUuid.toString(), "TEACHER");

        assertThat(pins).hasSize(1);
    }

    @Test
    void getPins_schoolStudentOnUnpublishedContext_throwsNotFound() {
        HistoricalContext context = context(false, null);
        when(contextRepository.findById(context.getContextId())).thenReturn(Optional.of(context));

        assertThatThrownBy(() -> mapPinService.getPins(
                context.getContextId().toString(), null, UUID.randomUUID().toString(), "SCHOOL_STUDENT"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getPins_guestOnUnpublishedContext_throwsNotFound() {
        HistoricalContext context = context(false, null);
        when(contextRepository.findById(context.getContextId())).thenReturn(Optional.of(context));

        assertThatThrownBy(() -> mapPinService.getPins(context.getContextId().toString(), null, null, null))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(mapPinRepository, never()).findAdminPinsByContextAndYear(any(), any());
    }

    @Test
    void createPin_teacherOnUnpublishedContext_savesUserPin() {
        UUID callerUuid = UUID.randomUUID();
        HistoricalContext context = context(false, null);
        when(contextRepository.findById(context.getContextId())).thenReturn(Optional.of(context));
        when(userRepository.findById(callerUuid)).thenReturn(Optional.of(User.builder().uid(callerUuid).build()));
        when(mapPinRepository.save(any(MapPin.class))).thenAnswer(inv -> {
            MapPin p = inv.getArgument(0);
            p.setPinId(UUID.randomUUID());
            return p;
        });

        MapPinResponse response = mapPinService.createPin(
                context.getContextId().toString(), createRequest(), callerUuid.toString(), "TEACHER");

        assertThat(response.getPinOwnerType()).isEqualTo("USER");
    }

    @Test
    void createPin_schoolStudentOnUnpublishedContext_throwsNotFound() {
        UUID callerUuid = UUID.randomUUID();
        HistoricalContext context = context(false, null);
        when(contextRepository.findById(context.getContextId())).thenReturn(Optional.of(context));
        when(userRepository.findById(callerUuid)).thenReturn(Optional.of(User.builder().uid(callerUuid).build()));

        assertThatThrownBy(() -> mapPinService.createPin(
                context.getContextId().toString(), createRequest(), callerUuid.toString(), "SCHOOL_STUDENT"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(mapPinRepository, never()).save(any());
    }

    @Test
    void updatePin_teacherOwnPinOnUnpublishedContext_updates() {
        UUID callerUuid = UUID.randomUUID();
        HistoricalContext context = context(false, null);
        MapPin pin = pin(context, callerUuid, "USER");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));
        when(mapPinRepository.save(any(MapPin.class))).thenAnswer(inv -> inv.getArgument(0));
        UpdateMapPinRequest request = new UpdateMapPinRequest();
        request.setLabel("New");

        MapPinResponse response = mapPinService.updatePin(context.getContextId().toString(),
                pin.getPinId().toString(), request, callerUuid.toString(), "TEACHER");

        assertThat(response.getLabel()).isEqualTo("New");
    }

    @Test
    void deletePin_teacherOwnPinOnSoftDeletedContext_throwsNotFound() {
        UUID callerUuid = UUID.randomUUID();
        HistoricalContext context = context(true, LocalDateTime.now(ZoneOffset.UTC));
        MapPin pin = pin(context, callerUuid, "USER");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));

        assertThatThrownBy(() -> mapPinService.deletePin(context.getContextId().toString(),
                pin.getPinId().toString(), callerUuid.toString(), "TEACHER"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(mapPinRepository, never()).delete(any());
    }

    @Test
    void deletePin_teacherOnColleaguesPin_throwsForbidden() {
        School school = School.builder().id(UUID.randomUUID()).build();
        User teacher = User.builder().uid(UUID.randomUUID()).school(school).build();
        HistoricalContext context = schoolContext(school);
        MapPin pin = pin(context, UUID.randomUUID(), "ADMIN");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));

        assertThatThrownBy(() -> mapPinService.deletePin(context.getContextId().toString(),
                pin.getPinId().toString(), teacher.getUid().toString(), "TEACHER"))
                .isInstanceOf(ForbiddenException.class);
        verify(mapPinRepository, never()).delete(any());
    }

    @Test
    void deletePin_teacherOnOwnOfficialPin_deletes() {
        School school = School.builder().id(UUID.randomUUID()).build();
        User teacher = User.builder().uid(UUID.randomUUID()).school(school).build();
        HistoricalContext context = schoolContext(school);
        MapPin pin = pin(context, teacher.getUid(), "ADMIN");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));

        mapPinService.deletePin(context.getContextId().toString(), pin.getPinId().toString(),
                teacher.getUid().toString(), "TEACHER");

        verify(mapPinRepository).delete(pin);
    }

    @Test
    void deletePin_contentAdminOnAnotherAdminsPin_deletes() {
        HistoricalContext context = context(true, null);
        MapPin pin = pin(context, UUID.randomUUID(), "ADMIN");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));

        mapPinService.deletePin(context.getContextId().toString(), pin.getPinId().toString(),
                UUID.randomUUID().toString(), "CONTENT_ADMIN");

        verify(mapPinRepository).delete(pin);
    }

    @Test
    void createPin_teacherOnColleaguesContext_throwsForbidden() {
        School school = School.builder().id(UUID.randomUUID()).build();
        User teacher = User.builder().uid(UUID.randomUUID()).school(school).build();
        HistoricalContext context = schoolContext(school);
        context.setCreatedBy(User.builder().uid(UUID.randomUUID()).build());
        when(contextRepository.findById(context.getContextId())).thenReturn(Optional.of(context));
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));

        assertThatThrownBy(() -> mapPinService.createPin(context.getContextId().toString(),
                createRequest(), teacher.getUid().toString(), "TEACHER"))
                .isInstanceOf(ForbiddenException.class);
        verify(mapPinRepository, never()).save(any());
    }

    @Test
    void createPin_teacherOnOwnContext_createsOfficialPin() {
        School school = School.builder().id(UUID.randomUUID()).build();
        User teacher = User.builder().uid(UUID.randomUUID()).school(school).build();
        HistoricalContext context = schoolContext(school);
        context.setCreatedBy(teacher);
        when(contextRepository.findById(context.getContextId())).thenReturn(Optional.of(context));
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(mapPinRepository.save(any(MapPin.class))).thenAnswer(inv -> {
            MapPin saved = inv.getArgument(0);
            saved.setPinId(UUID.randomUUID());
            return saved;
        });

        MapPinResponse response = mapPinService.createPin(context.getContextId().toString(),
                createRequest(), teacher.getUid().toString(), "TEACHER");

        assertThat(response.getPinOwnerType()).isEqualTo("ADMIN");
    }

    @Test
    void updatePin_teacherOnColleaguesContext_throwsForbidden() {
        School school = School.builder().id(UUID.randomUUID()).build();
        User teacher = User.builder().uid(UUID.randomUUID()).school(school).build();
        User colleague = User.builder().uid(UUID.randomUUID()).school(school).build();
        HistoricalContext context = schoolContext(school);
        context.setCreatedBy(colleague);
        MapPin pin = pin(context, colleague.getUid(), "ADMIN");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        UpdateMapPinRequest request = new UpdateMapPinRequest();
        request.setLatitude(10.0);

        assertThatThrownBy(() -> mapPinService.updatePin(context.getContextId().toString(),
                pin.getPinId().toString(), request, teacher.getUid().toString(), "TEACHER"))
                .isInstanceOf(ForbiddenException.class);
        verify(mapPinRepository, never()).save(any());
    }

    @Test
    void updatePin_teacherOnOwnContext_movesPin() {
        School school = School.builder().id(UUID.randomUUID()).build();
        User teacher = User.builder().uid(UUID.randomUUID()).school(school).build();
        HistoricalContext context = schoolContext(school);
        context.setCreatedBy(teacher);
        MapPin pin = pin(context, teacher.getUid(), "ADMIN");
        when(mapPinRepository.findByPinIdAndDeletedAtIsNull(pin.getPinId())).thenReturn(Optional.of(pin));
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(mapPinRepository.save(any(MapPin.class))).thenAnswer(inv -> inv.getArgument(0));
        UpdateMapPinRequest request = new UpdateMapPinRequest();
        request.setLatitude(10.0);

        MapPinResponse response = mapPinService.updatePin(context.getContextId().toString(),
                pin.getPinId().toString(), request, teacher.getUid().toString(), "TEACHER");

        assertThat(response.getLatitude()).isEqualTo(10.0);
    }

    private HistoricalContext schoolContext(School school) {
        return HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .isPublished(true)
                .school(school)
                .contentScope(ContentScope.SCHOOL_WIDE)
                .build();
    }

    private CreateMapPinRequest createRequest() {
        CreateMapPinRequest request = new CreateMapPinRequest();
        request.setLabel("Study pin");
        request.setLatitude(21.0);
        request.setLongitude(105.0);
        request.setPinYear(1954);
        return request;
    }

    @Test
    void softDeleteAllPinsForContext_stampsGivenTimestamp() {
        HistoricalContext context = context(true, null);
        MapPin p1 = pin(context, UUID.randomUUID(), "ADMIN");
        MapPin p2 = pin(context, UUID.randomUUID(), "USER");
        LocalDateTime t = LocalDateTime.of(2026, 11, 28, 10, 0, 0, 123_456_000);
        when(mapPinRepository.findByHistoricalContext_ContextIdAndDeletedAtIsNull(context.getContextId()))
                .thenReturn(List.of(p1, p2));

        mapPinService.softDeleteAllPinsForContext(context.getContextId().toString(), t);

        assertThat(p1.getDeletedAt()).isEqualTo(t);
        assertThat(p2.getDeletedAt()).isEqualTo(t);
    }

    @Test
    void restorePinsForContext_clearsPinsWithMatchingTimestamp() {
        HistoricalContext context = context(true, null);
        LocalDateTime t = LocalDateTime.of(2026, 11, 28, 10, 0, 0, 123_456_000);
        MapPin p1 = pin(context, UUID.randomUUID(), "USER");
        p1.setDeletedAt(t);
        when(mapPinRepository.findByHistoricalContext_ContextIdAndDeletedAt(context.getContextId(), t))
                .thenReturn(List.of(p1));

        mapPinService.restorePinsForContext(context.getContextId().toString(), t);

        assertThat(p1.getDeletedAt()).isNull();
        verify(mapPinRepository).saveAll(List.of(p1));
    }

    @Test
    void createPin_studentFromOtherSchoolOnSchoolLocalContext_throwsNotFound() {
        UUID schoolAId = UUID.randomUUID();
        UUID schoolBId = UUID.randomUUID();
        UUID studentBUid = UUID.randomUUID();
        HistoricalContext schoolAContext = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .isPublished(true)
                .school(com.historytalk.entity.school.School.builder().id(schoolAId).build())
                .build();
        User studentB = User.builder()
                .uid(studentBUid)
                .school(com.historytalk.entity.school.School.builder().id(schoolBId).build())
                .build();

        when(contextRepository.findById(schoolAContext.getContextId())).thenReturn(Optional.of(schoolAContext));
        when(userRepository.findById(studentBUid)).thenReturn(Optional.of(studentB));

        assertThatThrownBy(() -> mapPinService.createPin(
                schoolAContext.getContextId().toString(), createRequest(), studentBUid.toString(), "SCHOOL_STUDENT"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(mapPinRepository, never()).save(any());
    }

    @Test
    void createPin_externalCustomerOnSchoolLocalContext_throwsNotFound() {
        UUID schoolAId = UUID.randomUUID();
        UUID customerUid = UUID.randomUUID();
        HistoricalContext schoolAContext = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .isPublished(true)
                .school(com.historytalk.entity.school.School.builder().id(schoolAId).build())
                .build();
        User customer = User.builder().uid(customerUid).school(null).build();

        when(contextRepository.findById(schoolAContext.getContextId())).thenReturn(Optional.of(schoolAContext));
        when(userRepository.findById(customerUid)).thenReturn(Optional.of(customer));

        assertThatThrownBy(() -> mapPinService.createPin(
                schoolAContext.getContextId().toString(), createRequest(), customerUid.toString(), "CUSTOMER"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(mapPinRepository, never()).save(any());
    }

    @Test
    void createPin_studentFromSameSchoolOnPublishedLocalContext_succeeds() {
        UUID schoolAId = UUID.randomUUID();
        UUID studentAUid = UUID.randomUUID();
        com.historytalk.entity.school.School schoolA = com.historytalk.entity.school.School.builder().id(schoolAId).build();
        HistoricalContext schoolAContext = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .isPublished(true)
                .school(schoolA)
                .build();
        User studentA = User.builder().uid(studentAUid).school(schoolA).build();

        when(contextRepository.findById(schoolAContext.getContextId())).thenReturn(Optional.of(schoolAContext));
        when(userRepository.findById(studentAUid)).thenReturn(Optional.of(studentA));
        when(mapPinRepository.save(any(MapPin.class))).thenAnswer(inv -> {
            MapPin saved = inv.getArgument(0);
            saved.setPinId(UUID.randomUUID());
            return saved;
        });

        MapPinResponse response = mapPinService.createPin(
                schoolAContext.getContextId().toString(), createRequest(), studentAUid.toString(), "SCHOOL_STUDENT");

        assertThat(response.getPinOwnerType()).isEqualTo("USER");
        verify(mapPinRepository).save(any(MapPin.class));
    }

    // ── Class-only local contexts: only their classes (and the school's teachers / admins) reach the pins ──

    @Test
    void getPins_studentOfAnotherClassOnClassOnlyContext_throwsNotFound() {
        School school = School.builder().id(UUID.randomUUID()).build();
        HistoricalContext classOnly = classOnlyContext(school);
        User student = User.builder().uid(UUID.randomUUID()).school(school).build();
        when(contextRepository.findById(classOnly.getContextId())).thenReturn(Optional.of(classOnly));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        when(contentAccessPolicy.canView(classOnly, student, "SCHOOL_STUDENT")).thenReturn(false);

        assertThatThrownBy(() -> mapPinService.getPins(
                classOnly.getContextId().toString(), null, student.getUid().toString(), "SCHOOL_STUDENT"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(mapPinRepository, never()).findVisiblePinsForUser(any(), any(), any());
    }

    @Test
    void createPin_studentOfAnotherClassOnClassOnlyContext_throwsNotFound() {
        School school = School.builder().id(UUID.randomUUID()).build();
        HistoricalContext classOnly = classOnlyContext(school);
        User student = User.builder().uid(UUID.randomUUID()).school(school).build();
        when(contextRepository.findById(classOnly.getContextId())).thenReturn(Optional.of(classOnly));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        when(contentAccessPolicy.canView(classOnly, student, "SCHOOL_STUDENT")).thenReturn(false);

        assertThatThrownBy(() -> mapPinService.createPin(
                classOnly.getContextId().toString(), createRequest(), student.getUid().toString(), "SCHOOL_STUDENT"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(mapPinRepository, never()).save(any());
    }

    @Test
    void getPins_studentOfAssignedClassOnClassOnlyContext_returnsPins() {
        School school = School.builder().id(UUID.randomUUID()).build();
        HistoricalContext classOnly = classOnlyContext(school);
        User student = User.builder().uid(UUID.randomUUID()).school(school).build();
        when(contextRepository.findById(classOnly.getContextId())).thenReturn(Optional.of(classOnly));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        when(contentAccessPolicy.canView(classOnly, student, "SCHOOL_STUDENT")).thenReturn(true);
        when(mapPinRepository.findVisiblePinsForUser(classOnly.getContextId(), null, student.getUid())).thenReturn(List.of());

        assertThat(mapPinService.getPins(
                classOnly.getContextId().toString(), null, student.getUid().toString(), "SCHOOL_STUDENT")).isEmpty();
    }

    @Test
    void getPins_teacherOfSchoolOnClassOnlyContext_skipsClassCheck() {
        School school = School.builder().id(UUID.randomUUID()).build();
        HistoricalContext classOnly = classOnlyContext(school);
        User teacher = User.builder().uid(UUID.randomUUID()).school(school).build();
        when(contextRepository.findById(classOnly.getContextId())).thenReturn(Optional.of(classOnly));
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(mapPinRepository.findAdminPinsByContextAndYear(classOnly.getContextId(), null)).thenReturn(List.of());

        assertThat(mapPinService.getPins(
                classOnly.getContextId().toString(), null, teacher.getUid().toString(), "TEACHER")).isEmpty();
        verify(contentAccessPolicy, never()).canView(any(HistoricalContext.class), any(User.class), any());
    }

    private HistoricalContext classOnlyContext(School school) {
        return HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .isPublished(true)
                .school(school)
                .contentScope(ContentScope.CLASS_ONLY)
                .build();
    }

    private HistoricalContext context(boolean published, LocalDateTime deletedAt) {
        return HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .isPublished(published)
                .deletedAt(deletedAt)
                .build();
    }

    private MapPin pin(HistoricalContext context, UUID ownerUid, String ownerType) {
        return MapPin.builder()
                .pinId(UUID.randomUUID())
                .historicalContext(context)
                .createdBy(User.builder().uid(ownerUid).build())
                .pinOwnerType(ownerType)
                .label("Old")
                .latitude(21.0)
                .longitude(105.0)
                .pinYear(1954)
                .build();
    }
}
