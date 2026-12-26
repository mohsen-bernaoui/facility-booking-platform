package io.github.mohsenbernaoui.booking.resource;

public record ResourceView(Long id, long version, String name, ResourceType type, String location, int capacity,
        String description, boolean active) {

    public static ResourceView of(Resource r) {
        return new ResourceView(r.getId(), r.getVersion(), r.getName(), r.getType(), r.getLocation(),
                r.getCapacity(), r.getDescription(), r.isActive());
    }
}
