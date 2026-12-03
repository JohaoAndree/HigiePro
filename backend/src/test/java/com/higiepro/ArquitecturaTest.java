package com.higiepro;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Reglas de gobierno del monolito modular (7.2 §5): los módulos se comunican solo por sus paquetes "api"
 * y los adaptadores de proveedores externos quedan confinados en la capa de Integración (ESCC-17).
 */
class ArquitecturaTest {
    private static JavaClasses clases;

    @BeforeAll
    static void importar() {
        clases = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("com.higiepro");
    }

    private static void soloPorApi(String modulo) {
        noClasses().that().resideOutsideOfPackage("com.higiepro." + modulo + "..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.higiepro." + modulo + ".domain..", "com.higiepro." + modulo + ".service..",
                        "com.higiepro." + modulo + ".controller..", "com.higiepro." + modulo + ".consumer..")
                .because("7.2 §5.1: otros módulos solo pueden usar la interfaz pública com.higiepro." + modulo + ".api")
                .check(clases);
    }

    @Test
    void clientesSoloSeUsaPorSuApi() { soloPorApi("clientes"); }

    @Test
    void pedidosSoloSeUsaPorSuApi() { soloPorApi("pedidos"); }

    @Test
    void atencionSoloSeUsaPorSuApi() { soloPorApi("atencion"); }

    @Test
    void ecommerceNoEsUsadoPorOtrosModulos() { soloPorApi("ecommerce"); }

    @Test
    void dashboardYNotificacionesSonConsumidores() {
        soloPorApi("dashboard");
        soloPorApi("notificaciones");
    }

    @Test
    void adaptadoresDeProveedoresConfinadosEnIntegracion() {
        noClasses().that().resideOutsideOfPackage("com.higiepro.integracion..")
                .should().dependOnClassesThat().resideInAnyPackage("com.higiepro.integracion.inventario..", "com.higiepro.integracion.pagos..",
                        "com.higiepro.integracion.catalogo..")
                .because("ESCC-17: cambiar de proveedor solo toca la capa de Integración; los módulos dependen de integracion.api")
                .check(clases);
    }

    @Test
    void integracionNoDependeDeModulosDeNegocio() {
        noClasses().that().resideInAPackage("com.higiepro.integracion..")
                .should().dependOnClassesThat().resideInAnyPackage("com.higiepro.clientes..", "com.higiepro.pedidos..", "com.higiepro.atencion..",
                        "com.higiepro.ecommerce..", "com.higiepro.dashboard..", "com.higiepro.notificaciones..")
                .because("La capa anticorrupción no impone ni consume reglas de negocio (4.6.1)")
                .check(clases);
    }

    @Test
    void sinCiclosEntreModulosDeNegocio() {
        slices().matching("com.higiepro.(clientes|pedidos|atencion|ecommerce|notificaciones|dashboard|integracion)..")
                .should().beFreeOfCycles()
                .check(clases);
    }
}
