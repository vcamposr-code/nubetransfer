package cl.utem.nubetransfer.transferencias.saga;

import cl.utem.nubetransfer.transferencias.cliente.CuentasClient;
import cl.utem.nubetransfer.transferencias.cliente.CuentasNegocioException;
import cl.utem.nubetransfer.transferencias.cliente.OperacionCuentas;
import cl.utem.nubetransfer.transferencias.dominio.EstadoTransferencia;
import cl.utem.nubetransfer.transferencias.dominio.Transferencia;
import cl.utem.nubetransfer.transferencias.dominio.TransferenciaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static cl.utem.nubetransfer.transferencias.dominio.EstadoTransferencia.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Pruebas unitarias de la Saga con Mockito (sin base de datos ni red). */
class SagaOrquestadorTest {
    private TransferenciaRepository repo;
    private EstadosService estados;
    private CuentasClient cuentas;
    private SagaOrquestador saga;
    private Transferencia t;

    @BeforeEach
    void preparar() {
        repo = mock(TransferenciaRepository.class);
        estados = mock(EstadosService.class);
        cuentas = mock(CuentasClient.class);
        saga = new SagaOrquestador(repo, estados, cuentas, 3, 40);
        t = new Transferencia("k1", "hash", 1L, 2L, new BigDecimal("10000"));
        when(repo.findById(t.getId())).thenReturn(Optional.of(t));
        // EstadosService simulado: aplica el cambio sobre el objeto en memoria
        when(estados.cambiar(any(UUID.class), any(EstadoTransferencia.class), anyString())).thenAnswer(inv -> {
            t.cambiarEstado(inv.getArgument(1), inv.getArgument(2));
            return t;
        });
        when(estados.cambiar(any(UUID.class), any(EstadoTransferencia.class), anyString(), anyString())).thenAnswer(inv -> {
            t.cambiarEstado(inv.getArgument(1), inv.getArgument(2));
            t.setCodigoError(inv.getArgument(3));
            return t;
        });
        when(estados.registrarIntento(any(UUID.class), anyString())).thenAnswer(inv -> {
            t.registrarIntento(inv.getArgument(1));
            return t;
        });
    }

    @Test
    void caminoFeliz_terminaCompletada() {
        assertEquals(COMPLETADA, saga.avanzar(t.getId()).getEstado());
        verify(cuentas).debitar(1L, t.getId() + "-D", t.getId(), t.getMonto());
        verify(cuentas).acreditar(2L, t.getId() + "-C", t.getId(), t.getMonto());
        verify(cuentas, never()).revertir(anyString());
    }

    @Test
    void fondosInsuficientes_terminaRechazadaSinCompensar() {
        when(cuentas.debitar(anyLong(), anyString(), any(), any()))
                .thenThrow(new CuentasNegocioException(422, "FONDOS_INSUFICIENTES", "sin saldo"));
        Transferencia fin = saga.avanzar(t.getId());
        assertEquals(RECHAZADA, fin.getEstado());
        assertEquals("FONDOS_INSUFICIENTES", fin.getCodigoError());
        verify(cuentas, never()).acreditar(anyLong(), anyString(), any(), any());
        verify(cuentas, never()).revertir(anyString());
    }

    @Test
    void destinoBloqueado_compensaElDebito() {
        when(cuentas.acreditar(anyLong(), anyString(), any(), any()))
                .thenThrow(new CuentasNegocioException(422, "CUENTA_BLOQUEADA", "bloqueada"));
        assertEquals(COMPENSADA, saga.avanzar(t.getId()).getEstado());
        verify(cuentas).revertir(t.getId() + "-D");
    }

    @Test
    void timeoutEnCredito_quedaEnVerificacionYNoCompensa() {
        when(cuentas.acreditar(anyLong(), anyString(), any(), any())).thenThrow(new ResourceAccessException("Read timed out"));
        assertEquals(EN_VERIFICACION, saga.avanzar(t.getId()).getEstado());
        verify(cuentas, never()).revertir(anyString());
    }

    @Test
    void verificacion_creditoSiAplicado_terminaCompletadaSinCompensar() {
        t.cambiarEstado(EN_VERIFICACION, "timeout");
        OperacionCuentas op = new OperacionCuentas();
        op.aplicada = true;
        when(cuentas.consultarOperacion(t.getId() + "-C")).thenReturn(op);
        assertEquals(COMPLETADA, saga.avanzar(t.getId()).getEstado());
        verify(cuentas, never()).revertir(anyString());
        verify(cuentas, never()).acreditar(anyLong(), anyString(), any(), any());
    }

    @Test
    void cuentasCaido_quedaCreadaParaElJob() {
        when(cuentas.debitar(anyLong(), anyString(), any(), any())).thenThrow(new ResourceAccessException("Connection refused"));
        Transferencia fin = saga.avanzar(t.getId());
        assertEquals(CREADA, fin.getEstado());
        assertEquals(1, fin.getIntentos());
    }
}
