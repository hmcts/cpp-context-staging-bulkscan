package uk.gov.moj.cpp.stagingbulkscan.event.processor;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.justice.services.messaging.JsonEnvelope.envelopeFrom;
import static uk.gov.justice.services.messaging.JsonObjects.createObjectBuilder;
import static uk.gov.justice.services.test.utils.core.messaging.MetadataBuilderFactory.metadataWithRandomUUID;
import static uk.gov.justice.services.test.utils.core.reflection.ReflectionUtil.setField;

import uk.gov.justice.json.schemas.domains.sjp.command.UpdateDefendantDetailsApi;
import uk.gov.justice.services.common.converter.JsonObjectToObjectConverter;
import uk.gov.justice.services.common.converter.ObjectToJsonObjectConverter;
import uk.gov.justice.services.common.converter.jackson.ObjectMapperProducer;
import uk.gov.justice.services.core.sender.Sender;
import uk.gov.justice.services.messaging.Envelope;
import uk.gov.justice.services.messaging.JsonEnvelope;
import uk.gov.justice.stagingbulkscan.domain.Address;
import uk.gov.justice.stagingbulkscan.domain.ContactDetails;
import uk.gov.justice.stagingbulkscan.domain.Defendant;
import uk.gov.justice.stagingbulkscan.domain.Gender;
import uk.gov.justice.stagingbulkscan.domain.PleaType;
import uk.gov.justice.stagingbulkscan.domain.Title;
import uk.gov.moj.cpp.stagingbulkscan.domain.event.DefendantDetailsUpdateRequested;
import uk.gov.moj.cpp.stagingbulkscan.domain.event.DefendantDetailsUpdated;
import uk.gov.moj.cpp.stagingbulkscan.domain.event.PleaDetailsUpdated;
import uk.gov.moj.cpp.stagingbulkscan.domain.plea.DefendantCourtOptions;
import uk.gov.moj.cpp.stagingbulkscan.domain.plea.DefendantPlea;
import uk.gov.moj.cpp.stagingbulkscan.domain.plea.DisabilityNeeds;
import uk.gov.moj.cpp.stagingbulkscan.domain.plea.Interpreter;
import uk.gov.moj.cpp.stagingbulkscan.event.service.SJPService;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.json.JsonObject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
public class DefendantDetailsEventProcessorTest {

    private static final String DEFENDANT_DETAILS_UPDATED_EVENT = "stagingbulkscan.events.defendant-details-updated";
    private static final String DEFENDANT_PLEA_DETAILS_UPDATED_EVENT = "stagingbulkscan.events.plea-details-updated";

    @Mock
    private Sender sender;

    @Captor
    private ArgumentCaptor<Envelope<?>> envelopeArgumentCaptor;

    @Spy
    private final ObjectToJsonObjectConverter objectToJsonObjectConverter = new ObjectToJsonObjectConverter();

    @Spy
    private final JsonObjectToObjectConverter jsonObjectToObjectConverter = new JsonObjectToObjectConverter();

    @InjectMocks
    private DefendantDetailsEventProcessor defendantDetailsEventProcessor;

    @Mock
    private SJPService sjpService;

    @BeforeEach
    public void setup() {
        setField(this.jsonObjectToObjectConverter, "objectMapper", new ObjectMapperProducer().objectMapper());
        setField(this.objectToJsonObjectConverter, "mapper", new ObjectMapperProducer().objectMapper());
    }

    @Test
    public void shouldHandleDefendantDetailsUpdateRequested() {
        final UUID scanDocumentId = UUID.randomUUID();
        final UUID scanEnvelopeId = UUID.randomUUID();
        final String caseUrn = "TVL987654321";
        final DefendantDetailsUpdateRequested defendantDetailsUpdateRequested = new DefendantDetailsUpdateRequested(scanEnvelopeId, scanDocumentId, caseUrn);
        final JsonEnvelope event = envelopeFrom(metadataWithRandomUUID(DefendantDetailsUpdateRequested.EVENT_NAME),
                this.objectToJsonObjectConverter.convert(defendantDetailsUpdateRequested));
        final Defendant defendant = Defendant.defendant().build();
        when(sjpService.getDefendantDetailsByCaseUrn(caseUrn, event, scanEnvelopeId, scanDocumentId)).thenReturn(defendant);
        defendantDetailsEventProcessor.defendantDetailsUpdateRequested(event);
        verify(this.sender, times(1)).send(this.envelopeArgumentCaptor.capture());
        final Defendant defendantMatcher = (Defendant) this.envelopeArgumentCaptor.getValue().payload();
        assertThat(defendant, is(defendantMatcher));
    }

    @Test
    public void shouldHandleDefendantDetailsUpdateCommand() {
        final UUID scanDocumentId = UUID.randomUUID();
        final UUID caseId = UUID.randomUUID();
        final UUID envelopeId = UUID.randomUUID();
        final UUID defendantId = UUID.randomUUID();

        final ContactDetails contactDetails = ContactDetails.contactDetails()
                .withEmail("jsmith@hmcts.net")
                .withMobile("0790418411")
                .build();

        final Address address = Address.address().withAddress1("line 1").withAddress2("line2").withAddress3("line3").build();

        final DefendantDetailsUpdated.Builder builder = new DefendantDetailsUpdated.Builder();
        builder.withScanDocumentId(scanDocumentId)
                .withCaseId(caseId)
                .withScanEnvelopeId(envelopeId)
                .withId(defendantId)
                .withTitle(Title.MR).withFirstName("john").withLastName("Smith").withDateOfBirth("01/01/2010")
                .withGender(Gender.MALE)
                .withEmail("jsmith@hmcts.net")
                .withNationalInsuranceNumber("ABC1212121").withContactDetails(contactDetails)
                .withAddress(address);
        final JsonEnvelope event = envelopeFrom(metadataWithRandomUUID(DEFENDANT_DETAILS_UPDATED_EVENT),
                this.objectToJsonObjectConverter.convert(builder.build()));

        defendantDetailsEventProcessor.updateDefendantAdditionalDetails(event);

        verify(this.sender, times(1)).send(this.envelopeArgumentCaptor.capture());
        final JsonObject jsonObject = (JsonObject) this.envelopeArgumentCaptor.getValue().payload();
        final UpdateDefendantDetailsApi updateDefendantDetailsApi = jsonObjectToObjectConverter.convert(jsonObject, UpdateDefendantDetailsApi.class);
        assertThat(updateDefendantDetailsApi.getAddress().getAddress1(), is(address.getAddress1()));
        assertThat(updateDefendantDetailsApi.getEmail(), is(contactDetails.getEmail()));
        assertThat(updateDefendantDetailsApi.getContactNumber().getMobile(), is(contactDetails.getMobile()));
    }

    @Test
    public void updateDefendantAdditionalDetails_whenCompanyDefendant_shouldSendLegalEntityNameAndNoPersonFields() {
        final UUID caseId = UUID.randomUUID();
        final UUID defendantId = UUID.randomUUID();

        final ContactDetails contactDetails = ContactDetails.contactDetails()
                .withEmail("company@example.com")
                .withMobile("07700900002")
                .build();
        final Address address = Address.address().withAddress1("1 Company Street").withPostcode("AB1 2CD").build();

        final DefendantDetailsUpdated companyDetailsUpdated = new DefendantDetailsUpdated.Builder()
                .withScanDocumentId(UUID.randomUUID())
                .withCaseId(caseId)
                .withScanEnvelopeId(UUID.randomUUID())
                .withId(defendantId)
                .withLegalEntityName("Example Trading Ltd")
                .withEmail("company@example.com")
                .withContactDetails(contactDetails)
                .withAddress(address)
                .build();
        final JsonEnvelope event = envelopeFrom(metadataWithRandomUUID(DEFENDANT_DETAILS_UPDATED_EVENT),
                this.objectToJsonObjectConverter.convert(companyDetailsUpdated));

        defendantDetailsEventProcessor.updateDefendantAdditionalDetails(event);

        verify(this.sender, times(1)).send(this.envelopeArgumentCaptor.capture());
        assertThat(this.envelopeArgumentCaptor.getValue().metadata().name(), is("sjp.update-defendant-details"));
        final JsonObject payload = (JsonObject) this.envelopeArgumentCaptor.getValue().payload();
        assertThat(payload.getString("legalEntityName"), is("Example Trading Ltd"));
        assertThat(payload.getString("caseId"), is(caseId.toString()));
        assertThat(payload.getString("defendantId"), is(defendantId.toString()));
        assertThat(payload.getJsonObject("address").getString("address1"), is("1 Company Street"));
        assertThat(payload.getJsonObject("address").getString("postcode"), is("AB1 2CD"));
        assertThat(payload.getJsonObject("contactNumber").getString("mobile"), is("07700900002"));
        assertThat(payload.containsKey("firstName"), is(false));
        assertThat(payload.containsKey("lastName"), is(false));
        assertThat(payload.containsKey("dateOfBirth"), is(false));
        assertThat(payload.containsKey("gender"), is(false));
        assertThat(payload.containsKey("title"), is(false));
    }

    @Test
    public void updateDefendantAdditionalDetails_whenIndividualDefendant_shouldNotSendLegalEntityName() {
        final DefendantDetailsUpdated individualDetailsUpdated = new DefendantDetailsUpdated.Builder()
                .withScanDocumentId(UUID.randomUUID())
                .withCaseId(UUID.randomUUID())
                .withScanEnvelopeId(UUID.randomUUID())
                .withId(UUID.randomUUID())
                .withFirstName("john").withLastName("Smith")
                .withGender(Gender.MALE)
                .withContactDetails(ContactDetails.contactDetails().withMobile("07700900003").build())
                .withAddress(Address.address().withAddress1("line 1").build())
                .build();
        final JsonEnvelope event = envelopeFrom(metadataWithRandomUUID(DEFENDANT_DETAILS_UPDATED_EVENT),
                this.objectToJsonObjectConverter.convert(individualDetailsUpdated));

        defendantDetailsEventProcessor.updateDefendantAdditionalDetails(event);

        verify(this.sender, times(1)).send(this.envelopeArgumentCaptor.capture());
        final JsonObject payload = (JsonObject) this.envelopeArgumentCaptor.getValue().payload();
        assertThat(payload.containsKey("legalEntityName"), is(false));
        assertThat(payload.getString("firstName"), is("john"));
        assertThat(payload.getString("gender"), is("Male"));
    }

    @Test
    public void updateDefendantAdditionalDetails_whenNoContactDetails_shouldSendEmptyContactNumber() {
        final DefendantDetailsUpdated withoutContactDetails = new DefendantDetailsUpdated.Builder()
                .withScanDocumentId(UUID.randomUUID())
                .withCaseId(UUID.randomUUID())
                .withScanEnvelopeId(UUID.randomUUID())
                .withId(UUID.randomUUID())
                .withLegalEntityName("Example Trading Ltd")
                .withAddress(Address.address().withAddress1("1 Company Street").build())
                .build();
        final JsonEnvelope event = envelopeFrom(metadataWithRandomUUID(DEFENDANT_DETAILS_UPDATED_EVENT),
                this.objectToJsonObjectConverter.convert(withoutContactDetails));

        defendantDetailsEventProcessor.updateDefendantAdditionalDetails(event);

        verify(this.sender, times(1)).send(this.envelopeArgumentCaptor.capture());
        final JsonObject payload = (JsonObject) this.envelopeArgumentCaptor.getValue().payload();
        // SJP's UpdateDefendantDetailsHandler reads contactNumber unconditionally
        assertThat(payload.containsKey("contactNumber"), is(true));
    }

    @Test
    public void shouldHandleDefendantPleaUpdateCommand() {
        final UUID caseId = UUID.randomUUID();
        final UUID offenceId = UUID.randomUUID();
        final DefendantCourtOptions defendantCourtOptions =
                new DefendantCourtOptions(false, new Interpreter("english", false), new DisabilityNeeds("none", false));

        List<DefendantPlea> defendantPleas = new ArrayList<>();
        defendantPleas.add(new DefendantPlea(caseId, offenceId, PleaType.GUILTY, false));

        final PleaDetailsUpdated pleaDetailsUpdated = new PleaDetailsUpdated(caseId, defendantCourtOptions, defendantPleas);

        final JsonEnvelope event = envelopeFrom(metadataWithRandomUUID(DEFENDANT_PLEA_DETAILS_UPDATED_EVENT),
                this.objectToJsonObjectConverter.convert(pleaDetailsUpdated));

        final JsonObject fakePayload = createObjectBuilder().add("caseId", caseId.toString()).build();

        when(sjpService.updateDefendantPlea(event)).thenReturn(fakePayload);

        defendantDetailsEventProcessor.updateDefendantPlea(event);

        verify(this.sender, times(1)).send(this.envelopeArgumentCaptor.capture());
        final JsonObject jsonObject = (JsonObject) this.envelopeArgumentCaptor.getValue().payload();
        assertThat(jsonObject, is(fakePayload));
    }

}
