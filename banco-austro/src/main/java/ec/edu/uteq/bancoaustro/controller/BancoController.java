package ec.edu.uteq.bancoaustro.controller;

import java.util.List;
import java.util.Map;
import ec.edu.uteq.bancoaustro.service.ConsultaDistribuidaService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/banco")
public class BancoController {

    private final ConsultaDistribuidaService service;

    public BancoController(ConsultaDistribuidaService service) {
        this.service = service;
    }

    @GetMapping("/saldo/{numero}")
    public Map<String, Object> saldo(@PathVariable String numero) {
        return service.consultarSaldo(numero);
    }

    @GetMapping("/clientes")
    public Map<String, Object> clientes() {
        return service.listarTodosLosClientes();
    }

    @PostMapping("/transferencia")
    public Map<String, Object> transferencia(@RequestBody TransferenciaRequest request) {
        return service.transferir(
                request.getCuentaOrigen(),
                request.getCuentaDestino(),
                request.getMonto());
    }
}