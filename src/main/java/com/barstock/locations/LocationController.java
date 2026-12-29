package com.barstock.locations;
import com.barstock.model.BarLocation;
import com.barstock.repository.BarLocationRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController @RequestMapping("/api/locations")
public class LocationController {
    private final BarLocationRepository locations;
    public LocationController(BarLocationRepository locations){this.locations=locations;}
    public record Input(@NotBlank @Size(max=120) String name,@NotBlank @Size(max=250) String address){}
    public record View(Long id,String name,String address){}
    @GetMapping public List<View> list(){return locations.findAllByOrderByNameAscIdAsc().stream().map(LocationController::view).toList();}
    @PostMapping @ResponseStatus(HttpStatus.CREATED) @Transactional public View create(@Valid @RequestBody Input input){
        return view(locations.save(new BarLocation(clean(input.name()),clean(input.address()))));
    }
    @PutMapping("/{id}") @Transactional public View edit(@PathVariable Long id,@Valid @RequestBody Input input){
        var location=locations.lockById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Localización no encontrada."));
        location.rename(clean(input.name()),clean(input.address()));return view(location);
    }
    private static View view(BarLocation l){return new View(l.getId(),l.getName(),l.getAddress());}
    private static String clean(String value){
        String result=value.strip();
        if(result.isBlank()||result.codePoints().anyMatch(Character::isISOControl))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Introduce un nombre y una dirección válidos, sin saltos de línea.");
        return result;
    }
}
