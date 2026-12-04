package cl.utem.nubetransfer.cuentas.dominio;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;

public interface CuentaRepository extends JpaRepository<Cuenta, Long> {

    /**
     * Debito atomico en UNA sentencia: solo descuenta si hay saldo y la cuenta esta ACTIVA.
     * Devuelve 0 filas si no hay fondos o la cuenta esta bloqueada. No hay ventana entre "leer" y "descontar".
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE cuenta SET saldo = saldo - :monto, version = version + 1 " +
            "WHERE id = :id AND saldo >= :monto AND estado = 'ACTIVA'", nativeQuery = true)
    int debitar(@Param("id") Long id, @Param("monto") BigDecimal monto);

    /** Credito: solo a cuentas ACTIVAS (una cuenta BLOQUEADA provoca la falla definitiva de la demo). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE cuenta SET saldo = saldo + :monto, version = version + 1 " +
            "WHERE id = :id AND estado = 'ACTIVA'", nativeQuery = true)
    int acreditar(@Param("id") Long id, @Param("monto") BigDecimal monto);

    /** Reversa (compensacion): devuelve el dinero aunque la cuenta este bloqueada. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE cuenta SET saldo = saldo + :monto, version = version + 1 WHERE id = :id", nativeQuery = true)
    int revertir(@Param("id") Long id, @Param("monto") BigDecimal monto);

    @Query(value = "SELECT saldo FROM cuenta WHERE id = :id", nativeQuery = true)
    BigDecimal saldoActual(@Param("id") Long id);
}
