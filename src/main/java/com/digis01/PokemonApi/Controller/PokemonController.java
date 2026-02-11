package com.digis01.PokemonApi.Controller;

import com.digis01.PokemonApi.Service.PokemonService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.comparator.Comparators;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/pokemons")
public class PokemonController {

    @Autowired
    private PokemonService pokemonService;

    @GetMapping("/progress")
    @ResponseBody
    public Map<String, Object> getProgress() {
        Map<String, Object> response = new HashMap<>();

        if (!pokemonService.getIsDataLoaded()) {
            int currentCount = pokemonService.getCount();
            int currentTotal = pokemonService.getTotal();
            response.put("isDataLoaded", false);
            response.put("count", currentCount);
            response.put("total", currentTotal);

        } else {
            response.put("isDataLoaded", true);
            return response;

        }
        return response;
    }

    @GetMapping("/loadPokemons")
    @ResponseBody
    public List<Map<String, Object>> getAllPokemons() {
        return pokemonService.getAllPokemons();
    }

    @GetMapping()
    public String getPokemons(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean loadAll,
            Model model, RedirectAttributes redirectAttributes) {

        if (loadAll) {
            pokemonService.getPokemonsFilter().clear();
        }

        List<String> types = getPokemonTypes();
        model.addAttribute("types", types);

        List<String> regions = getPokemonRegions();
        model.addAttribute("regions", regions);

        // Verificar si los datos están cargados
        if (!pokemonService.getIsDataLoaded()) {
            if (pokemonService.getCount() == 0 || pokemonService.getTotal() == 0) {
                new Thread(() -> pokemonService.loadAllPokemons()).start();
            }
            return "Home/Loading";
        }

        List<Map<String, Object>> currentPokemons = !pokemonService.getPokemonsFilter().isEmpty()
                ? pokemonService.getPokemonsFilter()
                : pokemonService.getAllPokemons();

        // Si la lista está vacía, manda al usuario a la página de error
        if (currentPokemons.isEmpty() || pokemonService.getHasCriticalError()) {
            redirectAttributes.addFlashAttribute("error", "Error en el servidor. No se pudieron cargar los Pokémon.");
            pokemonService.setIsDataLoaded(false);
            pokemonService.setCount(0);
            pokemonService.setTotal(0);
            pokemonService.setHasCriticalError(false);
            return "Home/Error";
        }

        // Paginación
        currentPokemons = currentPokemons.stream()
                .sorted(Comparator.comparingInt(p -> (int) p.get("id")))
                .toList();

        int totalPokemons = currentPokemons.size();
        int totalPages = (int) Math.ceil((double) totalPokemons / size);
        int startIndex = page * size;
        int endIndex = Math.min(startIndex + size, totalPokemons);

        if (startIndex >= totalPokemons) {
            model.addAttribute("pokemones", new ArrayList<>());
            model.addAttribute("currentPage", page);
            model.addAttribute("totalPages", totalPages);
            return "Home/Home";
        }

        List<Map<String, Object>> paginatedPokemons = currentPokemons.subList(startIndex, endIndex);
        model.addAttribute("pokemones", paginatedPokemons);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("currentPage", page);

        return "Home/Home";
    }

    @GetMapping("/stats/json")
    @ResponseBody
    public List<Map<String, Object>> getGlobalStats() {
        return pokemonService.getGlobalStats();
    }

    @GetMapping("/stats/json/{id}")
    @ResponseBody
    public Map<String, Object> getPokemonStats(@PathVariable int id) {
        return pokemonService.getPokemon(id);
    }

    @PostMapping()
    public String filterPokemons(@RequestBody Map<String, Object> body, Model model,
            @RequestParam(defaultValue = "false") boolean loadAll) {
        // Recuperar parámetros del cuerpo de la solicitud
        List<String> regiones = body.get("regiones") != null ? (List<String>) body.get("regiones") : new ArrayList<>();
        List<String> tipos = body.get("tipos") != null ? (List<String>) body.get("tipos") : new ArrayList<>();
        List<String> nombres = body.get("nombres") != null ? (List<String>) body.get("nombres") : new ArrayList<>();
        int page = body.get("page") != null ? (int) body.get("page") : 0;
        int pageSize = body.get("pageSize") != null ? (int) body.get("pageSize") : 20;

        // Inicializar lista filtrada
        List<Map<String, Object>> filteredPokemons = pokemonService.getAllPokemons();

        // Filtrar por regiones
        if (!regiones.isEmpty()) {
            filteredPokemons = filteredPokemons.stream()
                    .filter(pokemon -> {
                        String region = (String) pokemon.get("region");
                        return regiones.stream().anyMatch(region::contains);
                    })
                    .collect(Collectors.toList());
        }

        // Filtrar por tipos
        if (!tipos.isEmpty()) {
            filteredPokemons = filteredPokemons.stream()
                    .filter(pokemon -> {
                        List<String> tipoObj = (List<String>) pokemon.get("types");
                        String tiposPokemon = tipoObj.toString().toLowerCase();
                        return tipos.stream().anyMatch(tiposPokemon::contains);
                    })
                    .collect(Collectors.toList());
        }

        // Filtrar por nombres
        if (!nombres.isEmpty()) {
            filteredPokemons = filteredPokemons.stream()
                    .filter(pokemon -> {
                        String nombre = pokemon.get("name").toString().toLowerCase();
                        return nombres.stream().anyMatch(nombre::contains);
                    })
                    .collect(Collectors.toList());
        }

        // Ordenar los resultados filtrados por ID
        filteredPokemons = filteredPokemons.stream()
                .sorted((p1, p2) -> {
                    int id1 = (int) p1.get("id");
                    int id2 = (int) p2.get("id");
                    return Integer.compare(id1, id2);
                })
                .collect(Collectors.toList());

        pokemonService.getPokemonsFilter().clear();
        pokemonService.getPokemonsFilter().addAll(filteredPokemons);

        // Paginación
        int totalElements = filteredPokemons.size();
        int totalPages = (int) Math.ceil((double) totalElements / pageSize);
        int startIndex = page * pageSize;
        int endIndex = Math.min(startIndex + pageSize, totalElements);

        // Validación para evitar índices fuera de rango
        if (startIndex >= totalElements) {
            model.addAttribute("pokemones", new ArrayList<>());
            model.addAttribute("currentPage", page);
            model.addAttribute("totalPages", totalPages);

            return "Home/Home";
        }

        // Sublistar pokemones
        List<Map<String, Object>> paginatedPokemons = filteredPokemons.subList(startIndex, endIndex);

        // Añadir datos al modelo
        model.addAttribute("pokemones", paginatedPokemons);
        model.addAttribute("currentPage", page);
        model.addAttribute("totalPages", totalPages);

        List<String> types = getPokemonTypes();
        model.addAttribute("types", types);

        List<String> regions = getPokemonRegions();
        model.addAttribute("regions", regions);

        return "Home/Home";
    }

    private List<String> getPokemonTypes() {
        List<String> types = new ArrayList<>();
        RestTemplate restTemplate = new RestTemplate();

        boolean success = false;
        int intentoTotal = 3;
        int intento = 0;
        while (!success && intento < intentoTotal) {
            try {
                String apiUrl = "https://pokeapi.co/api/v2/type";
                ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                        apiUrl, HttpMethod.GET, null,
                        new ParameterizedTypeReference<Map<String, Object>>() {
                });

                if (response.getBody() != null) {
                    success = true;
                    List<Map<String, Object>> results = (List<Map<String, Object>>) response.getBody().get("results");

                    // Crear una nueva lista antes de llenarla con los nombres
                    List<String> extractedTypes = results.stream()
                            .map(result -> (String) result.get("name"))
                            .sorted(String::compareTo)
                            .collect(Collectors.toList());

                    // Asignar la lista ordenada a `types`
                    types = extractedTypes;
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
            intento++;
            if (!success && intento < intentoTotal) {
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException ignored) {
                }
            }
        }

        if (!success) {
            System.err.println("Los 3 intentos fallaron para types.");
        }

        return types;
    }

    private List<String> getPokemonRegions() {
        List<String> regions = new ArrayList<>();
        RestTemplate restTemplate = new RestTemplate();

        try {
            String apiURL = "https://pokeapi.co/api/v2/generation/";
            ResponseEntity<Map<String, Object>> responseGeneration = restTemplate.exchange(
                    apiURL, HttpMethod.GET, null,
                    new ParameterizedTypeReference<Map<String, Object>>() {
            });

            if (responseGeneration.getBody() != null) {
                List<Map<String, Object>> results = (List<Map<String, Object>>) responseGeneration.getBody().get("results");

                for (Map<String, Object> result : results) {
                    String url = (String) result.get("url");

                    ResponseEntity<Map<String, Object>> responseDetail = restTemplate.exchange(
                            url, HttpMethod.GET, null,
                            new ParameterizedTypeReference<Map<String, Object>>() {
                    });

                    if (responseDetail.getBody() != null) {
                        Map<String, Object> mainRegion = (Map<String, Object>) responseDetail.getBody().get("main_region");
                        if (mainRegion != null) {
                            String regionName = (String) mainRegion.get("name");
                            regions.add(regionName);
                        }
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Error obteniendo regiones: " + e.getMessage());
        }

        return regions;
    }

    @GetMapping("/{id}")
    public String getPokemonByID(@PathVariable int id, Model model) {
        try {
            Map<String, Object> currentPokemon = pokemonService.getPokemon(id);
            model.addAttribute("pokemon", currentPokemon);

        } catch (Exception e) {
            System.err.println("Error inesperado: " + e.getMessage());
            model.addAttribute("error", "Ocurrió un error inesperado.");
        }

        return "Pokemon/Pokemon";
    }

    @GetMapping("/error")
    public String error() {
        return "Home/Error";
    }

}
