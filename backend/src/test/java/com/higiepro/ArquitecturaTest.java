package com.higiepro;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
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
                        "com.higiepro." + modulo + ".domain..", "com.higiepro." + modulo + ".repository..",
                        "com.higiepro." + modulo + ".service..", "com.higiepro." + modulo + ".controller..",
                        "com.higiepro." + modulo + ".consumer..")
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

    @Test
    void transaccionalesNoAccedenAInternosDeOtrosModulos() {
        List<String> modulos = List.of("clientes", "pedidos", "atencion", "ecommerce", "notificaciones", "dashboard");
        for (String origen : modulos) {
            for (String destino : modulos) {
                if (origen.equals(destino)) continue;
                String[] internosDestino = {
                        "com.higiepro." + destino + ".domain..",
                        "com.higiepro." + destino + ".repository..",
                        "com.higiepro." + destino + ".service..",
                        "com.higiepro." + destino + ".controller..",
                        "com.higiepro." + destino + ".consumer.."
                };
                noClasses().that().areAnnotatedWith(Transactional.class)
                        .and().resideInAPackage("com.higiepro." + origen + "..")
                        .should().dependOnClassesThat().resideInAnyPackage(internosDestino)
                        .allowEmptyShould(true)
                        .because("7.2 / CD-6.1: @Transactional en " + origen + " no debe acceder a clases internas ni repositorios de " + destino)
                        .check(clases);

                noMethods().that().areAnnotatedWith(Transactional.class)
                        .and().areDeclaredInClassesThat().resideInAPackage("com.higiepro." + origen + "..")
                        .should(new ArchCondition<JavaMethod>("no depender de paquetes internos de " + destino) {
                            @Override
                            public void check(JavaMethod metodo, ConditionEvents events) {
                                for (JavaAccess<?> acceso : metodo.getAccessesFromSelf()) {
                                    String pkg = acceso.getTargetOwner().getPackageName();
                                    if (pkg.startsWith("com.higiepro." + destino + ".") && !pkg.startsWith("com.higiepro." + destino + ".api")) {
                                        events.add(SimpleConditionEvent.violated(metodo,
                                                metodo.getFullName() + " accede a " + acceso.getTargetOwner().getName() + " dentro de @Transactional"));
                                    }
                                }
                            }
                        })
                        .allowEmptyShould(true)
                        .because("7.2 / CD-6.1: @Transactional en " + origen + " no debe acceder a paquetes internos de " + destino)
                        .check(clases);
            }
        }
    }
}
