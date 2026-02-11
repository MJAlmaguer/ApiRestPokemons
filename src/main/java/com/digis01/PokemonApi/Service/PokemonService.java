package com.digis01.PokemonApi.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

@Service
public class PokemonService {

    private final List<Map<String, Object>> allPokemons = new ArrayList<>();
    private final List<Map<String, Object>> pokemonsFilter = new ArrayList<>();
    private List<Map<String, Object>> globalStats = new ArrayList<>();
    private List<Map<String, Object>> pokemonsConError = new ArrayList<>();
    private volatile int count = 0;
    private volatile int total = 0;
    private volatile boolean isDataLoaded = false;
    private volatile boolean hasCriticalError = false;

    public boolean getHasCriticalError() {
        return hasCriticalError;
    }

    public synchronized List<Map<String, Object>> getAllPokemons() {
        return allPokemons;
    }

    public synchronized List<Map<String, Object>> getPokemonsFilter() {
        return pokemonsFilter;
    }

    public synchronized List<Map<String, Object>> getGlobalStats() {
        return globalStats;
    }

    public synchronized int getCount() {
        return count;
    }

    public synchronized int getTotal() {
        return total;
    }

    public synchronized void incrementCount() {
        count++; // Incrementar de manera segura el contador
    }

    public synchronized boolean getIsDataLoaded() {
        return isDataLoaded;
    }

    public void setIsDataLoaded(boolean isDataLoaded) {
        this.isDataLoaded = isDataLoaded;
    }

    public void setCount(int count) {
        this.count = count;
    }

    public void setTotal(int total) {
        this.total = total;
    }

    public void setGlobalStats(List<Map<String, Object>> globalStats) {
        this.globalStats = globalStats;
    }

    public void setPokemonsConError(List<Map<String, Object>> pokemonsConError) {
        this.pokemonsConError = pokemonsConError;
    }

    public void setHasCriticalError(boolean hasCriticalError) {
        this.hasCriticalError = hasCriticalError;
    }

    public void loadAllPokemons() {
        if (isDataLoaded) {
            return;
        }

        ExecutorService executor = Executors.newFixedThreadPool(10);
        try {
            String apiUrl = "https://pokeapi.co/api/v2/pokemon?limit=100000&offset=0";
            RestTemplate restTemplate = createRestTemplateWithTimeout();

            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                    apiUrl, HttpMethod.GET, null,
                    new ParameterizedTypeReference<Map<String, Object>>() {
            });

            if (response.getBody() != null) {
                List<Map<String, Object>> results = (List<Map<String, Object>>) response.getBody().get("results");

                total = results.size();
                for (Map<String, Object> pokemon : results) {
                    executor.submit(() -> {
                        boolean success = false;
                        int intentosTotal = 10;
                        int intento = 0;

                        while (!success && intento < intentosTotal) {
                            try {
                                String pokemonUrl = (String) pokemon.get("url");

                                ResponseEntity<Map<String, Object>> pokemonResponse = restTemplate.exchange(
                                        pokemonUrl, HttpMethod.GET, null,
                                        new ParameterizedTypeReference<Map<String, Object>>() {
                                });

                                if (pokemonResponse.getBody() != null) {
                                    success = true;

                                    Map<String, Object> pokemonData = pokemonResponse.getBody();

                                    List<Map<String, Object>> statsOrdenados = obtenerStatsOrdenados(pokemonData);
                                    List<Map<String, Object>> typesList = (List<Map<String, Object>>) pokemonData.get("types");
                                    List<String> typeColors = getColorsForTypes(typesList);

                                    Map<String, Object> pokemonConDatos = new HashMap<>();
                                    pokemonConDatos.put("name", pokemonData.get("name"));
                                    pokemonConDatos.put("id", pokemonData.get("id"));
                                    pokemonConDatos.put("image", obtenerImagen(pokemonData));
                                    pokemonConDatos.put("types", obtenerTipos(pokemonData));
                                    pokemonConDatos.put("stats", statsOrdenados);
                                    pokemonConDatos.put("backgroundGradient", String.join(" 30%, ", typeColors));

                                    List<Map<String, Object>> speciesData = obtenerSpecies(pokemonData);
                                    if (!speciesData.isEmpty()) {
                                        Map<String, Object> firstSpecies = speciesData.get(0);
                                        pokemonConDatos.put("habitat", firstSpecies.getOrDefault("habitat", "Desconocido"));
                                        pokemonConDatos.put("region", firstSpecies.getOrDefault("region", "No definida"));
                                    }

                                    synchronized (allPokemons) {
                                        allPokemons.add(pokemonConDatos);
                                    }

                                    synchronized (globalStats) {
                                        Map<String, Object> globalStatEntry = new HashMap<>();
                                        globalStatEntry.put("id", pokemonData.get("id"));
                                        globalStatEntry.put("name", pokemonData.get("name"));
                                        globalStatEntry.put("stats", statsOrdenados);

                                        globalStats.add(globalStatEntry);
                                    }
                                    incrementCount();
                                }
                            } catch (Exception e) {
                                System.err.println("Error en intento " + (intento + 1) + " para " + pokemon.get("name"));
                            }

                            intento++;
                            if (!success && intento < intentosTotal) {
                                try {
                                    Thread.sleep(2000);
                                } catch (InterruptedException ignored) {
                                }
                            }
                        }

                        if (!success) {
                            System.err.println("Los 10 intentos fallaron para " + pokemon.get("name"));
                            manejarErrorPokemon(pokemon);
                            hasCriticalError = true;
                            synchronized (allPokemons) {
                                allPokemons.clear();
                            }
                            synchronized (globalStats) {
                                globalStats.clear();
                            }
                            executor.shutdownNow();
                        }
                    });
                }
            }

            executor.shutdown();

            // Espera hasta que todos los hilos terminen antes de marcar como completado
            executor.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
            isDataLoaded = true;

        } catch (Exception e) {
            System.err.println("Error en la carga de Pokémon.");
        }
    }

    private void manejarErrorPokemon(Map<String, Object> pokemon) {
        Map<String, Object> errorData = new HashMap<>();
        errorData.put("name", pokemon.get("name"));
        errorData.put("id", pokemon.get("id"));
        errorData.put("image", null);
        errorData.put("types", Collections.emptyList());
        errorData.put("stats", Collections.emptyList());
        errorData.put("habitat", "Error");
        errorData.put("region", "Error");

        synchronized (pokemonsConError) {
            pokemonsConError.add(errorData);
        }
    }

    public Map<String, Object> getPokemon(int id) {
        Map<String, Object> pokemonCompleto = new HashMap<>();
        boolean success = false;
        int intentosTotal = 3;
        int intento = 0;

        while (!success && intento < intentosTotal) {
            try {
                String apiUrl = "https://pokeapi.co/api/v2/pokemon/";
                RestTemplate restTemplate = createRestTemplateWithTimeout();

                ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                        apiUrl + id, HttpMethod.GET, null,
                        new ParameterizedTypeReference<Map<String, Object>>() {
                });

                if (response.getBody() != null) {
                    success = true;
                    Map<String, Object> pokemon = response.getBody();

                    List<Map<String, Object>> typesList = (List<Map<String, Object>>) pokemon.get("types");
                    List<String> typeColors = getColorsForTypes(typesList);
                    List<Map<String, Object>> statsOrdenados = obtenerStatsOrdenados(pokemon);

                    int peso = (int) pokemon.get("weight");
                    double pesoKG = peso / 10.0;

                    int altura = (int) pokemon.get("height");
                    double alturaM = altura / 10.0;

                    pokemonCompleto.put("id", pokemon.get("id"));
                    pokemonCompleto.put("name", pokemon.get("name"));
                    pokemonCompleto.put("base_experience", pokemon.get("base_experience"));
                    pokemonCompleto.put("height", alturaM);
                    pokemonCompleto.put("weight", pesoKG);
                    pokemonCompleto.put("abilities", obtenerAbilities(pokemon));
                    pokemonCompleto.put("backgroundGradient", String.join(" 45%, ", typeColors));
                    pokemonCompleto.put("types", obtenerTipos(pokemon));
                    pokemonCompleto.put("stats", statsOrdenados);
                    List<Map<String, Object>> speciesData = obtenerSpecies(pokemon);
                    if (!speciesData.isEmpty()) {
                        Map<String, Object> firstSpecies = speciesData.get(0);

                        pokemonCompleto.put("habitat", firstSpecies.getOrDefault("habitat", "Desconocido"));
                        pokemonCompleto.put("generation", firstSpecies.getOrDefault("generation", "No definida"));
                        pokemonCompleto.put("region", firstSpecies.getOrDefault("region", "No definida"));

                        List<Map<String, Object>> flavorTexts = (List<Map<String, Object>>) firstSpecies.get("flavor_text_entries");

                        if (flavorTexts != null && !flavorTexts.isEmpty()) {
                            pokemonCompleto.put("flavor_text_entries", flavorTexts);
                        } else {
                            pokemonCompleto.put("flavor_text_entries", Collections.singletonList(Map.of("flavor_text", "Sin descripción disponible.")));
                        }
                    }

                    List<Map<String, Object>> heldItems = obtenerHeldItems(pokemon);
                    if (heldItems.isEmpty()) {
                        pokemonCompleto.put("heldItemsMessage", "No cuenta con objetos equipables.");
                    } else {
                        pokemonCompleto.put("heldItems", heldItems);
                    }

                    List<String> gifs = obtenerGIFs(pokemon);
                    pokemonCompleto.put("gifs", gifs.isEmpty() ? "desconocido" : gifs);
                }

            } catch (Exception e) {
                System.err.println("Error inesperado: " + e.getMessage());
            }

            intento++;
            if (!success && intento < intentosTotal) {
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException ignored) {
                }
            }
        }

        if (!success) {
            System.err.println("Los 3 intentos fallaron para " + pokemonCompleto.get("name"));
        }

        return pokemonCompleto;
    }

    private List<String> getColorsForTypes(List<Map<String, Object>> typesList) {
        // Crear la lista de tipos
        List<String> typeColors = new ArrayList<>();
        // Iterar la lista de tipos
        for (Map<String, Object> typeEntry : typesList) {
            // Mapear el tipo y color
            Map<String, String> typeData = (Map<String, String>) typeEntry.get("type");
            String typeName = typeData.get("name");

            switch (typeName) {
                case "grass":
                    typeColors.add("#3cb371");
                    break;
                case "poison":
                    typeColors.add("#c71585");
                    break;
                case "fire":
                    typeColors.add("#ff8c00");
                    break;
                case "flying":
                    typeColors.add("#8a2be2");
                    break;
                case "water":
                    typeColors.add("#6495ed");
                    break;
                case "fighting":
                    typeColors.add("#de3235");
                    break;
                case "dark":
                    typeColors.add("#1e1e1e");
                    break;
                case "psychic":
                    typeColors.add("#ff69b4");
                    break;
                case "rock":
                    typeColors.add("#deb887");
                    break;
                case "dragon":
                    typeColors.add("#00008b");
                    break;
                case "bug":
                    typeColors.add("#8fbc8f");
                    break;
                case "ghost":
                    typeColors.add("#8b008b");
                    break;
                case "ground":
                    typeColors.add("#f4a460");
                    break;
                case "ice":
                    typeColors.add("#80ffff");
                    break;
                case "normal":
                    typeColors.add("#808080");
                    break;
                case "electric":
                    typeColors.add("#eceb45");
                    break;
                case "fairy":
                    typeColors.add("#ffc0cb");
                    break;
                case "steel":
                    typeColors.add("#add8e6");
                    break;
                default:
                    typeColors.add("#808080");
                    break;
            }
        }
        return typeColors;
    }

    private List<Map<String, Object>> obtenerStatsOrdenados(Map<String, Object> pokemonData) {
        // Orden específico de las estadísticas
        List<String> statOrder = List.of("hp", "attack", "defense", "speed", "special-attack", "special-defense");

        // Obtener la lista de estadísticas
        List<Map<String, Object>> statsList = (List<Map<String, Object>>) pokemonData.get("stats");
        List<Map<String, Object>> orderedStats = new ArrayList<>();

        for (String statName : statOrder) {
            for (Map<String, Object> stat : statsList) {
                Map<String, String> statDetails = (Map<String, String>) stat.get("stat");
                if (statDetails.get("name").equals(statName)) {
                    Map<String, Object> statData = new HashMap<>();
                    statData.put("name", statName);
                    statData.put("base_stat", stat.get("base_stat"));
                    orderedStats.add(statData);
                    break;
                }
            }
        }

        return orderedStats;
    }

    private String obtenerImagen(Map<String, Object> pokemonData) {
        Map<String, Object> sprites = (Map<String, Object>) pokemonData.get("sprites");
        Map<String, Object> other = (Map<String, Object>) sprites.get("other");
        Map<String, String> officialArtwork = (Map<String, String>) other.get("official-artwork");
        return officialArtwork.get("front_default");
    }

    private List<String> obtenerTipos(Map<String, Object> pokemonData) {
        List<Map<String, Object>> typesList = (List<Map<String, Object>>) pokemonData.get("types");
        List<String> types = new ArrayList<>();
        for (Map<String, Object> type : typesList) {
            Map<String, String> typeData = (Map<String, String>) type.get("type");
            types.add(typeData.get("name"));
        }
        return types;
    }

    private List<Map<String, Object>> obtenerSpecies(Map<String, Object> pokemonData) {
        RestTemplate restTemplate = new RestTemplate();
        List<Map<String, Object>> resultList = new ArrayList<>();

        boolean success = false;
        int intentoTotal = 10;
        int intento = 0;
        while (!success && intento < intentoTotal) {
            try {
                Map<String, Object> species = (Map<String, Object>) pokemonData.get("species");
                String speciesUrl = (String) species.get("url");

                ResponseEntity<Map<String, Object>> specieResponse = restTemplate.exchange(
                        speciesUrl, HttpMethod.GET, null,
                        new ParameterizedTypeReference<Map<String, Object>>() {
                });

                if (specieResponse.getBody() != null) {
                    success = true;
                    Map<String, Object> speciesData = specieResponse.getBody();

                    Map<String, Object> speciesInfo = new HashMap<>();

                    // Obtener el hábitat
                    Map<String, Object> habitat = (Map<String, Object>) speciesData.get("habitat");
                    speciesInfo.put("habitat", habitat != null ? habitat.getOrDefault("name", "Desconocido") : "Desconocido");

                    // Filtrar descripciones en español
                    List<Map<String, Object>> flavorTextEntries = (List<Map<String, Object>>) speciesData.get("flavor_text_entries");
                    if (flavorTextEntries != null) {
                        List<Map<String, Object>> filteredList = flavorTextEntries.stream()
                                .filter(entry -> {
                                    Map<String, Object> language = (Map<String, Object>) entry.get("language");
                                    return language != null && "es".equals(language.get("name"));
                                })
                                .collect(Collectors.toList());

                        speciesInfo.put("flavor_text_entries", filteredList);
                    }

                    // Obtener la generación
                    Map<String, Object> generation = (Map<String, Object>) speciesData.get("generation");
                    if (generation != null) {
                        String generationUrl = (String) generation.get("url");

                        ResponseEntity<Map<String, Object>> generationResponse = restTemplate.exchange(
                                generationUrl, HttpMethod.GET, null,
                                new ParameterizedTypeReference<Map<String, Object>>() {
                        });

                        if (generationResponse.getBody() != null) {
                            Map<String, Object> generationData = generationResponse.getBody();
                            Map<String, Object> main_region = (Map<String, Object>) generationData.get("main_region");
                            speciesInfo.put("region", main_region != null ? main_region.getOrDefault("name", "Desconocida") : "Desconocida");
                            speciesInfo.put("generation", generation.get("name"));
                        }
                    }

                    // Agregar la información a la lista
                    resultList.add(speciesInfo);
                }
            } catch (Exception e) {
                System.err.println("Error al obtener especie para " + pokemonData.get("name") + ": " + e.getMessage());
            }

            intento++;
            if (!success && intento < intentoTotal) {
                try {
                    Thread.sleep(4000);
                } catch (InterruptedException ignored) {
                }
            }
        }

        if (!success) {
            System.err.println("Los 10 intentos fallaron para species.");
        }

        return resultList;
    }

    private List<Map<String, Object>> obtenerAbilities(Map<String, Object> pokemonData) {
        RestTemplate restTemplate = new RestTemplate();
        List<Map<String, Object>> habilidades = new ArrayList<>();
        try {
            List<Map<String, Object>> abilities = (List<Map<String, Object>>) pokemonData.get("abilities");
            for (Map<String, Object> abilityData : abilities) {
                Map<String, String> ability = (Map<String, String>) abilityData.get("ability");
                String abilityUrl = (String) ability.get("url");

                ResponseEntity<Map<String, Object>> abilityResponse = restTemplate.exchange(
                        abilityUrl, HttpMethod.GET, null,
                        new ParameterizedTypeReference<Map<String, Object>>() {
                });

                if (abilityResponse.getBody() != null) {
                    List<Map<String, Object>> names = (List<Map<String, Object>>) abilityResponse.getBody().get("names");
                    List<Map<String, Object>> flavorTextEntries = (List<Map<String, Object>>) abilityResponse.getBody().get("flavor_text_entries");

                    // Obtener el nombre en español                
                    Optional<String> nombre = names.stream()
                            .filter(nameFilter -> {
                                Map<String, Object> language = (Map<String, Object>) nameFilter.get("language");
                                return "es".equals(language.get("name"));
                            }).map(nameData -> (String) nameData.get("name"))
                            .findFirst();

                    // Obtener el flavor text en español
                    Optional<String> textoHabilidad = flavorTextEntries.stream()
                            .filter(textFilter -> {
                                Map<String, Object> language = (Map<String, Object>) textFilter.get("language");
                                return "es".equals(language.get("name"));
                            }).map(textData -> (String) textData.get("flavor_text"))
                            .findFirst();
                    // Si hay nombre en español, agregarlo a la lista con su descripción
                    if (nombre.isPresent()) {
                        Map<String, Object> habilidad = new HashMap<>();
                        habilidad.put("name", nombre.get());
                        habilidad.put("flavor_text", textoHabilidad.orElse("Sin descripción disponible."));
                        habilidades.add(habilidad);
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        return habilidades;
    }

    private List<String> obtenerGIFs(Map<String, Object> pokemonData) {
        List<String> gifs = new ArrayList<>();
        Map<String, Object> sprites = (Map<String, Object>) pokemonData.get("sprites");
        Map<String, Object> other = (Map<String, Object>) sprites.get("other");
        Map<String, String> showdown = (Map<String, String>) other.get("showdown");

        String frontDefault = showdown.get("front_default");
        String frontFemale = showdown.get("front_female") != null ? showdown.get("front_female") : frontDefault;
        String frontShiny = showdown.get("front_shiny");
        String frontShinyFemale = showdown.get("front_shiny_female") != null ? showdown.get("front_shiny_female") : frontShiny;

        if (frontDefault != null) {
            gifs.add(frontDefault);
        }
        if (frontFemale != null) {
            gifs.add(frontFemale);
        }
        if (frontShiny != null) {
            gifs.add(frontShiny);
        }
        if (frontShinyFemale != null) {
            gifs.add(frontShinyFemale);
        }

        return gifs;
    }

    private List<Map<String, Object>> obtenerHeldItems(Map<String, Object> pokemonData) {
        List<Map<String, Object>> objetosEquipables = new ArrayList<>();
        List<Map<String, Object>> heldItems = (List<Map<String, Object>>) pokemonData.get("held_items");

        RestTemplate restTemplate = new RestTemplate();

        if (heldItems != null && !heldItems.isEmpty()) {
            for (Map<String, Object> heldItem : heldItems) {
                Map<String, Object> item = (Map<String, Object>) heldItem.get("item");
                String itemUrl = (String) item.get("url");

                try {
                    ResponseEntity<Map<String, Object>> itemResponse = restTemplate.exchange(
                            itemUrl, HttpMethod.GET, null,
                            new ParameterizedTypeReference<Map<String, Object>>() {
                    }
                    );

                    if (itemResponse.getBody() != null) {
                        Map<String, Object> itemData = itemResponse.getBody();

                        String itemName = (String) itemData.get("name");
                        Map<String, Object> sprites = (Map<String, Object>) itemData.get("sprites");
                        String itemImage = (String) sprites.get("default");

                        List<Map<String, Object>> flavorTexts = (List<Map<String, Object>>) itemData.get("flavor_text_entries");
                        String flavorTextEs = "Descripción no disponible";

                        for (Map<String, Object> flavorText : flavorTexts) {
                            Map<String, Object> language = (Map<String, Object>) flavorText.get("language");
                            if ("es".equals(language.get("name"))) {
                                flavorTextEs = (String) flavorText.get("text");
                                break;
                            }
                        }

                        Map<String, Object> objeto = new HashMap<>();
                        objeto.put("name", itemName);
                        objeto.put("image", itemImage);
                        objeto.put("description", flavorTextEs);

                        objetosEquipables.add(objeto);
                    }

                } catch (Exception e) {
                    System.err.println("Error al obtener información de " + item.get("name") + ": " + e.getMessage());
                }
            }
        }

        return objetosEquipables;
    }

    private RestTemplate createRestTemplateWithTimeout() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(3000);

        return new RestTemplate(factory);
    }
}
