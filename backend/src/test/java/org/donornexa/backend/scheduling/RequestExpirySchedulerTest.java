package org.donornexa.backend.scheduling;

import org.donornexa.backend.service.RequestExpiryService;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class RequestExpirySchedulerTest {
    @Test
    void delegatesScheduledWorkToTheTransactionalService() {
        RequestExpiryService service = mock(RequestExpiryService.class);
        RequestExpiryScheduler scheduler = new RequestExpiryScheduler(service);

        scheduler.expireOverdueRequests();

        verify(service).expireOverdueRequests();
    }
}
