package io.github.mohsenbernaoui.booking.resource;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Version;

@Entity
public class Resource {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    private long version;
    private String name;
    @Enumerated(EnumType.STRING)
    private ResourceType type;
    private String location;
    private int capacity;
    private String description;
    private boolean active;

    protected Resource() {
    }

    public Resource(String name, ResourceType type, String location, int capacity, String description) {
        change(name, type, location, capacity, description, true);
    }

    public void change(String name, ResourceType type, String location, int capacity, String description,
            boolean active) {
        this.name = name;
        this.type = type;
        this.location = location;
        this.capacity = capacity;
        this.description = description;
        this.active = active;
    }

    public Long getId() { return id; }
    public long getVersion() { return version; }
    public String getName() { return name; }
    public ResourceType getType() { return type; }
    public String getLocation() { return location; }
    public int getCapacity() { return capacity; }
    public String getDescription() { return description; }
    public boolean isActive() { return active; }
}
