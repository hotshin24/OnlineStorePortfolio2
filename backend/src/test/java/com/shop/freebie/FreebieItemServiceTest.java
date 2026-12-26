package com.shop.freebie;

import com.shop.common.history.DataChangeLog;
import com.shop.common.persistence.NamedLock;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreebieItemServiceTest {
    @Test void unverifiedItemCannotStart() {
        var mapper = mock(FreebieMapper.class);
        var r = new FreebieRows.Item();
        r.freebieItemId = 1L; r.kcCertificationTargetCd = "UNVERIFIED"; r.useYn = "N";
        when(mapper.lockItem(1)).thenReturn(r);
        var service = new FreebieItemService(mapper, mock(NamedLock.class), mock(DataChangeLog.class), Clock.systemUTC());
        assertThatThrownBy(() -> service.start(1, 0)).hasMessageContaining("KC");
        verify(mapper, never()).updateItem(any());
    }
    @Test void targetRequiresCertificate() {
        var mapper = mock(FreebieMapper.class);
        var r = new FreebieRows.Item();
        r.freebieItemId = 1L; r.kcCertificationTargetCd = "TARGET"; r.useYn = "N";
        when(mapper.lockItem(1)).thenReturn(r);
        var service = new FreebieItemService(mapper, mock(NamedLock.class), mock(DataChangeLog.class), Clock.systemUTC());
        assertThatThrownBy(() -> service.start(1, 0)).hasMessageContaining("KC");
    }
}
