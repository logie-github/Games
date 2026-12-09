package com.logie.brink.engine

import kotlin.random.Random

/** How a room looks: untouched, turned over, or bloodstained. */
enum class RoomState { TIDY, RANSACKED, BLOODY }

/** A painted view of one kind of room, used when a house is explored. [file] is under assets/house_rooms. */
class RoomArt(val id: String, val label: String, val kind: RoomKind, val condition: RoomState = RoomState.TIDY) {
    val ransacked get() = condition == RoomState.RANSACKED
    val bloody get() = condition == RoomState.BLOODY
    val file get() = "house_rooms/$id.webp"
}

/** The art for rooms in generated houses. Each kind of room can have several looks; a house shows each look at most
 *  once per kind (until it has more rooms of the kind than looks) and keeps it until the next new game. */
object RoomArtCatalog {
    val all = listOf(
        RoomArt("yard_wrecked_cabinet", "Ransacked: storage cabinet forced", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_wrecked_toys", "Ransacked: toy boxes down the steps", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_wrecked_camp", "Ransacked: totes emptied on the lawn", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_wrecked_patio", "Ransacked: deck box and upended patio", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_wrecked_bench", "Ransacked: potting bench and broken gate", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_wrecked_shed", "Ransacked: shed emptied", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_barrel", "Rain barrel and clipped shrubs", RoomKind.YARD),
        RoomArt("yard_brick_patio", "Brick patio and bench", RoomKind.YARD),
        RoomArt("yard_feeder", "Bird feeder on an open lawn", RoomKind.YARD),
        RoomArt("yard_porch_swing", "Back porch swing", RoomKind.YARD),
        RoomArt("yard_stepping", "Stepping stones down the side", RoomKind.YARD),
        RoomArt("yard_beds", "Raised beds and watering can", RoomKind.YARD),
        RoomArt("yard_wrecked_bikes", "Ransacked: bike rack and a stripped wheel", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_wrecked_greenhouse", "Ransacked: greenhouse and seed trays", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_wrecked_cookout", "Ransacked: cookout knocked over", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_wrecked_deck", "Ransacked: suitcases under the deck", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_wrecked_pool", "Ransacked: pool patio", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_wrecked_playhouse", "Ransacked: playhouse and toys", RoomKind.YARD, RoomState.RANSACKED),
        RoomArt("yard_bloody_hammock", "Bloody: fallen hammock", RoomKind.YARD, RoomState.BLOODY),
        RoomArt("yard_bloody_steps", "Bloody: deck steps", RoomKind.YARD, RoomState.BLOODY),
        RoomArt("yard_bloody_gate", "Bloody: side gate", RoomKind.YARD, RoomState.BLOODY),
        RoomArt("yard_bloody_washing", "Bloody: sheet on the line", RoomKind.YARD, RoomState.BLOODY),
        RoomArt("yard_bloody_picnic", "Bloody: picnic table", RoomKind.YARD, RoomState.BLOODY),
        RoomArt("yard_bloody_birdbath", "Bloody: birdbath and wagon", RoomKind.YARD, RoomState.BLOODY),
        RoomArt("yard_picnic", "Picnic table and a young tree", RoomKind.YARD),
        RoomArt("yard_kettle", "Kettle grill and garden hose", RoomKind.YARD),
        RoomArt("yard_tin_shed", "Tin shed and deck box", RoomKind.YARD),
        RoomArt("yard_swings", "Swing set and shed", RoomKind.YARD),
        RoomArt("yard_sandbox", "Side yard with a sandbox", RoomKind.YARD),
        RoomArt("yard_garden", "Raised garden bed and lawn chair", RoomKind.YARD),
        RoomArt("yard_deck", "Deck table and hedge", RoomKind.YARD),
        RoomArt("yard_potting", "Trash bin and potting bench", RoomKind.YARD),
        RoomArt("yard_clothesline", "Clothesline and storm drain", RoomKind.YARD),
        RoomArt("yard_slide", "Toy slide and a ball", RoomKind.YARD),
        RoomArt("yard_firepit", "Fire pit under string lights", RoomKind.YARD),
        RoomArt("yard_trampoline", "Trampoline past the gate", RoomKind.YARD),
        RoomArt("yard_pool", "Paddling pool by the tap", RoomKind.YARD),
        RoomArt("yard_cornhole", "Cornhole boards", RoomKind.YARD),
        RoomArt("yard_hoop", "Basketball hoop on the hill", RoomKind.YARD),
        RoomArt("yard_goal", "Soccer goal and tall grass", RoomKind.YARD),
        RoomArt("yard_firewood", "Firewood rack by the fence", RoomKind.YARD),
        RoomArt("yard_wheelbarrow", "Retaining wall and wheelbarrow", RoomKind.YARD),
        RoomArt("garage_rafters", "Freezer, bins and a wagon", RoomKind.GARAGE),
        RoomArt("garage_teal_sedan", "Teal sedan and milk crates", RoomKind.GARAGE),
        RoomArt("garage_bike_rack", "Bike rack and helmets", RoomKind.GARAGE),
        RoomArt("garage_yard_bags", "Mower, rake and yard bags", RoomKind.GARAGE),
        RoomArt("garage_bare_bench", "Bare workbench and toolbox", RoomKind.GARAGE),
        RoomArt("garage_towels", "Washer, dryer and towels", RoomKind.GARAGE),
        RoomArt("garage_workbench", "Workbench and pegboard", RoomKind.GARAGE),
        RoomArt("garage_mower", "Lawn mower and garden shelf", RoomKind.GARAGE),
        RoomArt("garage_red_car", "Red car and folding chairs", RoomKind.GARAGE),
        RoomArt("garage_blue_sedan", "Blue sedan and oil shelf", RoomKind.GARAGE),
        RoomArt("garage_bikes", "Bicycles on a brick wall", RoomKind.GARAGE),
        RoomArt("garage_minivan", "Minivan and a scooter", RoomKind.GARAGE),
        RoomArt("garage_pickup", "Pickup and wall cabinet", RoomKind.GARAGE),
        RoomArt("garage_laundry", "Washer, dryer and shelves", RoomKind.GARAGE),
        RoomArt("garage_pingpong", "Ping-pong table and wagon", RoomKind.GARAGE),
        RoomArt("garage_suv", "Green SUV and sports gear", RoomKind.GARAGE),
        RoomArt("garage_canoe", "Canoe on sawhorses", RoomKind.GARAGE),
        RoomArt("garage_freezer", "Chest freezer and bare joists", RoomKind.GARAGE),
        RoomArt("garage_stroller", "White SUV, stroller and wagon", RoomKind.GARAGE),
        RoomArt("garage_scooter", "Scooter and stacked tyres", RoomKind.GARAGE),
        RoomArt("garage_potting", "Potting bench and wheelbarrow", RoomKind.GARAGE),
        RoomArt("garage_hatchback", "Maroon hatchback and drying rack", RoomKind.GARAGE),
        RoomArt("garage_gym", "Weight bench and mats", RoomKind.GARAGE),
        RoomArt("garage_wagon", "Station wagon and utility sink", RoomKind.GARAGE),
        RoomArt("garage_bloody_laundry", "Bloody: washer and spilled sheets", RoomKind.GARAGE, RoomState.BLOODY),
        RoomArt("garage_bloody_workbench", "Bloody: workbench and pegboard", RoomKind.GARAGE, RoomState.BLOODY),
        RoomArt("garage_bloody_sedan", "Bloody: sedan with the door open", RoomKind.GARAGE, RoomState.BLOODY),
        RoomArt("garage_bloody_bike", "Bloody: bicycle by the door", RoomKind.GARAGE, RoomState.BLOODY),
        RoomArt("garage_bloody_pickup", "Bloody: pickup bed under a blanket", RoomKind.GARAGE, RoomState.BLOODY),
        RoomArt("garage_bloody_trail", "Bloody: trail from the steps", RoomKind.GARAGE, RoomState.BLOODY),
        RoomArt("garage_wrecked_trailer", "Ransacked: trailer under a tarp", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_sewing", "Ransacked: sewing table and quilt", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_band", "Ransacked: amp, keyboard and rug", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_stairs", "Ransacked: cabinets and parts trays", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_van", "Ransacked: van with the seats out", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_freezer", "Ransacked: emptied chest freezer", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_camping", "Ransacked: camping gear", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_truck", "Ransacked: pickup and torn cabinet", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_shelf", "Ransacked: shelving fallen on the car", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_toolchest", "Ransacked: red tool chest", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_hatch", "Ransacked: hatchback stripped", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("garage_wrecked_sports", "Ransacked: sports locker and bike", RoomKind.GARAGE, RoomState.RANSACKED),
        RoomArt("kids_bunk", "Bunk beds", RoomKind.KIDS),
        RoomArt("kids_iron_bed", "Iron bed and wardrobe", RoomKind.KIDS),
        RoomArt("kids_basement", "Basement bedroom", RoomKind.KIDS),
        RoomArt("kids_attic", "Attic bedroom", RoomKind.KIDS),
        RoomArt("kids_bay_window", "Bay window bedroom", RoomKind.KIDS),
        RoomArt("kids_toddler", "Toddler room", RoomKind.KIDS),
        RoomArt("kids_music", "Music stand and dresser", RoomKind.KIDS),
        RoomArt("kids_boxes", "Desk and half-packed boxes", RoomKind.KIDS),
        RoomArt("kids_tv", "TV and game console", RoomKind.KIDS),
        RoomArt("kids_skate", "Skateboard and plaid bed", RoomKind.KIDS),
        RoomArt("kids_desk", "Single bed and study desk", RoomKind.KIDS),
        RoomArt("kids_iron_frame", "Iron frame bed and laundry basket", RoomKind.KIDS),
        RoomArt("kids_train", "Wooden train set", RoomKind.KIDS),
        RoomArt("kids_toddler_bed", "Toddler bed with rail", RoomKind.KIDS),
        RoomArt("kids_twin_beds", "Twin beds", RoomKind.KIDS),
        RoomArt("kids_baseball", "Baseball glove and desk", RoomKind.KIDS),
        RoomArt("kids_cards", "Trading cards on the floor", RoomKind.KIDS),
        RoomArt("kids_crayons", "Crayon desk and diorama", RoomKind.KIDS),
        RoomArt("kids_wrecked_unicorn", "Ransacked: unicorn poster, drawers out", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_toybox", "Ransacked: toy bin and dinosaur poster", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_puzzle", "Ransacked: puzzle pieces and stuffed seal", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_dollhouse", "Ransacked: dollhouse and flowered bedding", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_space", "Ransacked: space toys and star chart", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_console", "Ransacked: TV, console and blue walls", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_bunk", "Ransacked: bunk bed and spilled bins", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_models", "Ransacked: model planes and workbench", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_skates", "Ransacked: roller skates and rainbow poster", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_shells", "Ransacked: shells, rocks and stripped daybed", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_twin_beds", "Ransacked: twin beds and toppled bookcase", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_bloody_footprints", "Bloody: footprints from the hall", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_window", "Bloody: smears at the open window", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_ballet", "Bloody: spatter by the door, ballet shoes", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_aquarium", "Bloody: handprint, aquarium and space rug", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_library", "Bloody: dragged trail, twin beds", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_firstaid", "Bloody: first aid kit and trail to the closet", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_loft", "Bloody: loft bed and smeared dresser", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_drawings", "Bloody: drawings wall and desk", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_sewing", "Bloody: sewing table and toppled chair", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_toychest", "Bloody: toy chest under the window", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_boardgame", "Bloody: board game between twin beds", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_chair", "Bloody: overturned desk chair", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_wrecked_violin", "Ransacked: violin case and music stand", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("bath_striped_curtain", "Striped curtain and salmon walls", RoomKind.BATH),
        RoomArt("bath_glass_shower", "Glass shower and wood vanity", RoomKind.BATH),
        RoomArt("bath_towel_niche", "Towel niche and tub", RoomKind.BATH),
        RoomArt("bath_yellow_tile", "Yellow tile and wall sink", RoomKind.BATH),
        RoomArt("bath_blue_curtain", "Blue curtain, narrow", RoomKind.BATH),
        RoomArt("bath_powder_green", "Green powder room", RoomKind.BATH),
        RoomArt("bath_skylight", "Skylight and sliding tub doors", RoomKind.BATH),
        RoomArt("bath_basement", "Basement, glass block window", RoomKind.BATH),
        RoomArt("bath_attic_half", "Attic half bath", RoomKind.BATH),
        RoomArt("bath_green_tub", "Green tub surround", RoomKind.BATH),
        RoomArt("bath_laundry", "Shower and laundry closet", RoomKind.BATH),
        RoomArt("bath_double_sink", "Double sink", RoomKind.BATH),
        RoomArt("bath_striped_wallpaper", "Striped wallpaper half bath", RoomKind.BATH),
        RoomArt("bath_checker_radiator", "Checker floor and radiator", RoomKind.BATH),
        RoomArt("bath_navy_curtain", "Navy curtain and wall sink", RoomKind.BATH),
        RoomArt("bath_door_towel", "Towel on the door", RoomKind.BATH),
        RoomArt("bath_grab_bar", "Walk-in shower with grab bar", RoomKind.BATH),
        RoomArt("bath_attic_tub", "Attic bath with tub", RoomKind.BATH),
        RoomArt("bath_hex_tile", "Hex tile and green wainscot", RoomKind.BATH),
        RoomArt("bath_wide_mirror", "Wide mirror vanity", RoomKind.BATH),
        RoomArt("bath_runner_rug", "Runner rug and striped curtain", RoomKind.BATH),
        RoomArt("bath_pink_powder", "Pink powder room", RoomKind.BATH),
        RoomArt("bath_corner_shower", "Corner shower", RoomKind.BATH),
        RoomArt("bath_open_shelves", "Open shelves and beige tub", RoomKind.BATH),
        RoomArt("bath_wrecked_linen_closet", "Ransacked: linen closet emptied", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_vanity_doors", "Ransacked: vanity doors open", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_drawers", "Ransacked: drawers on the floor", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_basement", "Ransacked: basement, curtain rod down", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_green_tile", "Ransacked: green tile, tub panel off", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_medicine", "Ransacked: medicine cabinet emptied", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_clothes", "Ransacked: hamper tipped, clothes across the floor", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_shelf_unit", "Ransacked: shelf unit toppled", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_chute", "Ransacked: laundry chute and towels", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_tank_lid", "Ransacked: tank lid off", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_wire_rack", "Ransacked: wire rack toppled", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_wrecked_lockbox", "Ransacked: lockbox forced open", RoomKind.BATH, RoomState.RANSACKED),
        RoomArt("bath_bloody_sink", "Bloody: handprint on the sink", RoomKind.BATH, RoomState.BLOODY),
        RoomArt("bath_bloody_towels", "Bloody: soaked towels under the shelf", RoomKind.BATH, RoomState.BLOODY),
        RoomArt("bath_bloody_trail", "Bloody: trail to the linen closet", RoomKind.BATH, RoomState.BLOODY),
        RoomArt("bath_bloody_curtain", "Bloody: torn shower curtain", RoomKind.BATH, RoomState.BLOODY),
        RoomArt("bath_bloody_footprints", "Bloody: boot prints from the shower", RoomKind.BATH, RoomState.BLOODY),
        RoomArt("bath_bloody_firstaid", "Bloody: first aid kit on the floor", RoomKind.BATH, RoomState.BLOODY),
        RoomArt("living_blue_wall", "Blue walls and braided rug", RoomKind.LIVING),
        RoomArt("living_basement_panel", "Wood panelling and recliner", RoomKind.LIVING),
        RoomArt("living_patio_door", "Patio door and braided rug", RoomKind.LIVING),
        RoomArt("living_sunken_fireplace", "Sunken room with fireplace", RoomKind.LIVING),
        RoomArt("living_open_kitchen", "Open to the kitchen", RoomKind.LIVING),
        RoomArt("living_rocking_chair", "Rocking chair and plaid sofa", RoomKind.LIVING),
        RoomArt("living_corner_fireplace", "Corner fireplace", RoomKind.LIVING),
        RoomArt("living_blinds_entry", "Front door and blinds", RoomKind.LIVING),
        RoomArt("living_piano", "Upright piano", RoomKind.LIVING),
        RoomArt("living_stair_entry", "Stairs and front door", RoomKind.LIVING),
        RoomArt("living_under_stairs", "Den under the stairs", RoomKind.LIVING),
        RoomArt("living_puzzle_table", "Card table and futon", RoomKind.LIVING),
        RoomArt("living_drop_ceiling", "Basement with drop ceiling", RoomKind.LIVING),
        RoomArt("living_desk_alcove", "Writing desk alcove", RoomKind.LIVING),
        RoomArt("living_brick_hearth", "Brick hearth", RoomKind.LIVING),
        RoomArt("living_bay_window", "Bay window", RoomKind.LIVING),
        RoomArt("living_stereo", "Stereo and records", RoomKind.LIVING),
        RoomArt("living_two_doorways", "Two doorways", RoomKind.LIVING),
        RoomArt("living_pass_through", "Kitchen pass-through", RoomKind.LIVING),
        RoomArt("living_front_door", "Front door and bench", RoomKind.LIVING),
        RoomArt("living_basement_post", "Basement with post", RoomKind.LIVING),
        RoomArt("living_radio_console", "Radio console", RoomKind.LIVING),
        RoomArt("living_sectional_arch", "Sectional and arch", RoomKind.LIVING),
        RoomArt("living_fish_tank", "Fish tank and patio door", RoomKind.LIVING),
        RoomArt("living_bloody_card_table", "Bloodstained: sunken hearth and tipped card table", RoomKind.LIVING, RoomState.BLOODY),
        RoomArt("living_bloody_recliner", "Bloodstained: recliner in the corner", RoomKind.LIVING, RoomState.BLOODY),
        RoomArt("living_bloody_curtains", "Bloodstained: patio curtains", RoomKind.LIVING, RoomState.BLOODY),
        RoomArt("living_bloody_sectional", "Bloodstained: sectional sofa", RoomKind.LIVING, RoomState.BLOODY),
        RoomArt("living_bloody_rug", "Bloodstained: rug and tipped table", RoomKind.LIVING, RoomState.BLOODY),
        RoomArt("living_bloody_tv", "Bloodstained: TV and tipped sofa", RoomKind.LIVING, RoomState.BLOODY),
        RoomArt("living_wrecked_floor_vent", "Ransacked: rug pulled back, floor vent open", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_toys", "Ransacked: toy bin and lockbox", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_tv", "Ransacked: TV on the floor", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_closet", "Ransacked: coat closet pulled apart", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_albums", "Ransacked: photo albums", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_sofa", "Ransacked: sofa tipped and slit", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_games", "Ransacked: board games and chest", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_records", "Ransacked: record cabinet", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_hearth", "Ransacked: fireplace and rolled rug", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_coat_rack", "Ransacked: coat rack down by the front door", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_sewing", "Ransacked: sewing cabinet", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("living_wrecked_window_seat", "Ransacked: window seat", RoomKind.LIVING, RoomState.RANSACKED),
        RoomArt("master_green_spread", "Green spread and mirror dresser", RoomKind.MASTER),
        RoomArt("master_quilt_ensuite", "Ring quilt, ensuite door", RoomKind.MASTER),
        RoomArt("master_plaid", "Blue plaid, long dresser", RoomKind.MASTER),
        RoomArt("master_closet_shirts", "Louvred closet and hung shirts", RoomKind.MASTER),
        RoomArt("master_coral", "Coral spread, closet at the end", RoomKind.MASTER),
        RoomArt("master_attic_slope", "Attic slope, burgundy spread", RoomKind.MASTER),
        RoomArt("master_attic_gable", "Attic gable, patchwork quilt", RoomKind.MASTER),
        RoomArt("master_corner_windows", "Corner windows, sleigh bed", RoomKind.MASTER),
        RoomArt("master_brass_bed", "Brass bed and wardrobe", RoomKind.MASTER),
        RoomArt("master_patio", "Patio door and vertical blinds", RoomKind.MASTER),
        RoomArt("master_lamp_glow", "Lamp lit, tall dresser in the alcove", RoomKind.MASTER),
        RoomArt("master_captain_bed", "Bed with drawers, louvred closet", RoomKind.MASTER),
        RoomArt("master_cubbies", "Cubby shelf and grey bed", RoomKind.MASTER),
        RoomArt("master_modern", "Platform bed, white drawers", RoomKind.MASTER),
        RoomArt("master_green_wall", "Green walls, pale dresser", RoomKind.MASTER),
        RoomArt("master_wood_floor", "Wood floor, sliding closet", RoomKind.MASTER),
        RoomArt("master_tv", "Wall TV, ensuite door", RoomKind.MASTER),
        RoomArt("master_iron_bed", "Iron bed, navy sheets", RoomKind.MASTER),
        RoomArt("master_phone", "Bedside phone, sliding closet", RoomKind.MASTER),
        RoomArt("master_desk_alcove", "Desk alcove, bed with drawers", RoomKind.MASTER),
        RoomArt("master_ironing", "Ironing board, green wall", RoomKind.MASTER),
        RoomArt("master_fan", "Low bed and standing fan", RoomKind.MASTER),
        RoomArt("master_towel_bench", "Iron bed, bench of towels", RoomKind.MASTER),
        RoomArt("master_floor_mirror", "Leaning mirror, teal blanket", RoomKind.MASTER),
        RoomArt("master_wrecked_files", "Ransacked: files across the floor", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_headboard", "Ransacked: stripped bed", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_dresser", "Ransacked: dresser dragged out", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_jewelry", "Ransacked: jewelry boxes emptied", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_packing", "Ransacked: half-packed bags", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_frames", "Ransacked: frames torn open", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_corner", "Ransacked: corner bedroom", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_mattress", "Ransacked: mattress pulled off", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_suitcase", "Ransacked: open suitcase", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_desk", "Ransacked: desk emptied", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_drawer", "Ransacked: drawer on the floor", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_wrecked_chest", "Ransacked: blanket chest emptied", RoomKind.MASTER, RoomState.RANSACKED),
        RoomArt("master_bloody_headboard", "Blood up the headboard", RoomKind.MASTER, RoomState.BLOODY),
        RoomArt("master_bloody_drawer", "Blood by the window", RoomKind.MASTER, RoomState.BLOODY),
        RoomArt("master_bloody_mirror", "Blood on the closet mirror", RoomKind.MASTER, RoomState.BLOODY),
        RoomArt("master_bloody_ensuite", "Blood at the ensuite door", RoomKind.MASTER, RoomState.BLOODY),
        RoomArt("master_bloody_tv", "Blood across the TV wall", RoomKind.MASTER, RoomState.BLOODY),
        RoomArt("master_bloody_comforter", "Blood down the comforter", RoomKind.MASTER, RoomState.BLOODY),
        RoomArt("kitchen_galley_cart", "Galley with a rolling cart", RoomKind.KITCHEN),
        RoomArt("kitchen_white_u", "White U, black stove", RoomKind.KITCHEN),
        RoomArt("kitchen_table_window", "Table by the window", RoomKind.KITCHEN),
        RoomArt("kitchen_navy_island", "Navy cabinets, island with groceries", RoomKind.KITCHEN),
        RoomArt("kitchen_dark_peninsula", "Dark cabinets, stone peninsula", RoomKind.KITCHEN),
        RoomArt("kitchen_galley_runner", "Galley with a blue runner", RoomKind.KITCHEN),
        RoomArt("kitchen_under_stairs", "Pantry cupboard, stairs alongside", RoomKind.KITCHEN),
        RoomArt("kitchen_laundry_nook", "Galley to the laundry nook", RoomKind.KITCHEN),
        RoomArt("kitchen_breakfast_nook", "Galley to the breakfast nook", RoomKind.KITCHEN),
        RoomArt("kitchen_green", "Green cabinets, corner windows", RoomKind.KITCHEN),
        RoomArt("kitchen_patio", "Patio door, round table", RoomKind.KITCHEN),
        RoomArt("kitchen_pass_through", "Pass-through to the dining room", RoomKind.KITCHEN),
        RoomArt("kitchen_split_level", "Split level, dark cabinets", RoomKind.KITCHEN),
        RoomArt("kitchen_bay_window", "Bay window over the sink", RoomKind.KITCHEN),
        RoomArt("kitchen_pantry_doors", "Pantry doors, grey cabinets", RoomKind.KITCHEN),
        RoomArt("kitchen_back_door", "Back door, floral border", RoomKind.KITCHEN),
        RoomArt("kitchen_yellow_door", "Yellow door, drop-leaf table", RoomKind.KITCHEN),
        RoomArt("kitchen_island_cart", "Island cart, wood cabinets", RoomKind.KITCHEN),
        RoomArt("kitchen_open_plan", "Open plan, dark cabinets", RoomKind.KITCHEN),
        RoomArt("kitchen_butcher_cart", "Butcher block cart, tall pantry", RoomKind.KITCHEN),
        RoomArt("kitchen_navy_table", "Navy cabinets, table by the patio door", RoomKind.KITCHEN),
        RoomArt("kitchen_white_galley", "White galley, blind over the sink", RoomKind.KITCHEN),
        RoomArt("kitchen_sage_u", "Sage U, wide window", RoomKind.KITCHEN),
        RoomArt("kitchen_arch", "Through the arch, corner windows", RoomKind.KITCHEN),
        RoomArt("kitchen_wrecked_fridge", "Ransacked: fridge left open", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_shelves", "Ransacked: pantry shelves bare", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_cart", "Ransacked: cart tipped over", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_pantry", "Ransacked: pantry shelf collapsed", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_junk_drawer", "Ransacked: junk drawer on the counter", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_cutlery", "Ransacked: cutlery on the floor", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_rice", "Ransacked: rice spilled", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_plates", "Ransacked: broken plates", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_microwave", "Ransacked: microwave on the floor", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_bench", "Ransacked: bench seat opened", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_pots", "Ransacked: pots on the floor", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_wrecked_bins", "Ransacked: bins emptied", RoomKind.KITCHEN, RoomState.RANSACKED),
        RoomArt("kitchen_bloody_counter", "Blood down the counter", RoomKind.KITCHEN, RoomState.BLOODY),
        RoomArt("kitchen_bloody_sink", "Blood across the blinds and sink", RoomKind.KITCHEN, RoomState.BLOODY),
        RoomArt("kitchen_bloody_drag", "Blood dragged to the pantry", RoomKind.KITCHEN, RoomState.BLOODY),
        RoomArt("kitchen_bloody_table", "Blood over the table", RoomKind.KITCHEN, RoomState.BLOODY),
        RoomArt("kitchen_bloody_fridge", "Blood by the fridge", RoomKind.KITCHEN, RoomState.BLOODY),
        RoomArt("kitchen_bloody_handprints", "Handprints on the island", RoomKind.KITCHEN, RoomState.BLOODY),
    )

    fun of(kind: RoomKind, condition: RoomState = RoomState.TIDY) = all.filter { it.kind == kind && it.condition == condition }
    private fun conditionOf(id: Int, ransacked: Set<Int>, bloody: Set<Int>) =
        if (id in bloody) RoomState.BLOODY else if (id in ransacked) RoomState.RANSACKED else RoomState.TIDY

    /** Ensuites wear the bathroom looks, family rooms the living room ones. */
    fun artKind(kind: RoomKind) = when (kind) { RoomKind.ENSUITE -> RoomKind.BATH; RoomKind.FAMILY -> RoomKind.LIVING; RoomKind.ADULT, RoomKind.GUEST -> RoomKind.MASTER; else -> kind }

    fun byId(id: String) = all.firstOrNull { it.id == id }

    /** Room id to art for every room of [plan] that has art ([ransacked] rooms get the turned-over looks, [bloody] rooms the bloodstained ones), decided by [seed] alone so a house looks the same each visit. */
    fun assign(plan: Plan, seed: Long, ransacked: Set<Int> = emptySet(), bloody: Set<Int> = emptySet()): Map<Int, RoomArt> {
        val out = HashMap<Int, RoomArt>()
        val rnd = Random(seed * 31 + 17)
        for (kind in plan.rooms.map { artKind(it.kind) }.distinct()) {
            for (cond in RoomState.values()) {
                // a kind with no looks for a state wears its tidy ones
                val looks = of(kind, cond).ifEmpty { if (cond == RoomState.TIDY) emptyList() else of(kind) }; if (looks.isEmpty()) continue
                var bag = looks.shuffled(rnd)
                for (r in plan.rooms.filter { artKind(it.kind) == kind && conditionOf(it.id, ransacked, bloody) == cond }) {
                    if (bag.isEmpty()) bag = looks.shuffled(rnd)
                    out[r.id] = bag.first(); bag = bag.drop(1)
                }
            }
        }
        return out
    }
}

/** One room of a house being explored: its look and the things in it that can be searched. */
class VisitRoom(val roomId: Int, val name: String, val art: RoomArt, val fixtures: List<Fixture>)

/** A walk through the rooms of [house] that have art. What state each room is in (most untouched, some turned over,
 *  a few bloodstained) and which look it wears come from the neighbourhood's seed, so they hold until a new game. */
class HouseVisit(val house: MapHouse, val rooms: List<VisitRoom>, val plan: Plan, private val neighborhood: Neighborhood? = null,
                 private val zombieIds: List<String> = emptyList(),
                 /** The survivors in the house on this visit, by room id: the family at home and any band passing through. */
                 private val people: MutableMap<Int, Band> = HashMap()) {
    /** The survivors in the current room, if any. */
    val band: Band? get() = people[room.roomId]
    /** [b] is no longer in the house (beaten, or gone on their way). */
    fun gone(b: Band) { people.values.remove(b) }
    val bands: Collection<Band> get() = people.values
    /** [b] has walked into the current room (the people of the house coming home): they are met there from now on. */
    fun arrived(b: Band) { people[room.roomId] = b }
    /** The people lying dead in the house are put out of sight; returns how many there were. */
    fun hide(): Int = rooms.sumOf { neighborhood?.hide(house, it.roomId) ?: 0 }
    fun roomOf(b: Band): Int? = people.entries.firstOrNull { it.value === b }?.key

    /** The zombies still in the current room, by model id. */
    val zombies: List<String> get() = neighborhood?.zombies(house, room.roomId, room.art.condition, zombieIds) ?: emptyList()

    /** One zombie of the current room with model [id] has been put down. */
    fun killed(id: String) { neighborhood?.zombies(house, room.roomId, room.art.condition, zombieIds); neighborhood?.killed(house, room.roomId, id) }
    /** The dead lying in the current room. */
    val bodies: List<Body> get() = neighborhood?.bodies(house, room.roomId) ?: emptyList()
    /** Somebody fell at ([x], [y]) on the current room's floor on [day], and stays there. */
    fun fell(model: String, human: Boolean, look: Int, x: Float, y: Float, day: Int) { neighborhood?.fell(house, room.roomId, Body(model, human, look, x, y, day)) }
    /** How many times the current room has been cleared and found again by other zombies: they are tougher each time. */
    val wave: Int get() = neighborhood?.wave(house, room.roomId) ?: 0

    /** How much of a racket has been made, 0..1: searching, forcing locks and fighting add to it, quiet drains it.
     *  Full, it brings one more of the dead into the room. */
    var noise = 0f
        private set
    /** Adds to the noise; true when it has brought something in. */
    fun din(amount: Float, rnd: Random = Random.Default): Boolean {
        noise += amount; if (noise < 1f) return false
        noise = AFTER
        val n = neighborhood ?: return false; if (zombieIds.isEmpty()) return false
        n.zombies(house, room.roomId, room.art.condition, zombieIds).add(zombieIds[rnd.nextInt(zombieIds.size)]); return true
    }
    fun hush(seconds: Float) { noise = (noise - seconds * DRAIN).coerceAtLeast(0f) }

    /** What there is to do in this house, until it is done. */
    val quest: Quest? get() = neighborhood?.let { n -> n.quest(house).takeIf { !n.questDone(house) } }
    internal var keepsake: Pair<Int, String>? = null
    internal var family: Band? = null
    private fun key(f: Fixture) = "${house.id}/${room.roomId}/${f.id}"
    /** About one thing in five is locked until picked or forced; a gun cabinet always is. */
    fun locked(f: Fixture): Boolean { val n = neighborhood ?: return false
        return key(f) !in n.unlocked && key(f) !in n.opened && (f.name == Loot.GUN_CABINET || Random(n.seed * 2_347L + key(f).hashCode()).nextFloat() < LOCKED) }
    /** Whether [f] can be forced with what is in [bag]: anything but a gun cabinet can be kicked in; a gun cabinet takes
     *  a crowbar, an axe, a tyre iron, a tool kit or a drill ([Gear.pry]), and is just as loud. */
    fun forceable(f: Fixture, bag: Inventory): Boolean = f.name != Loot.GUN_CABINET || bag.slots.any { it != null && it.id in Gear.pry }
    /** The lock gives to a pick: what is behind a lock is worth having. */
    fun unlock(f: Fixture, game: Game, rnd: Random = Random.Default) {
        val n = neighborhood ?: return; n.unlocked += key(f)
        contents(f); n.stash(house, room.roomId, f.id, f.name, room.art.condition, room.art.kind).add(Loot.bonus(rnd))
        game.record.locks++; game.feats()
    }
    /** The lock gives to a boot, loudly; true when the noise has brought something in. */
    fun force(f: Fixture, rnd: Random = Random.Default): Boolean { neighborhood?.unlocked?.add(key(f)); return din(FORCE, rnd) }
    /** The first look into [f]: what there is to say about it (the keepsake, a curio). */
    fun open(f: Fixture, game: Game): List<String> {
        val n = neighborhood ?: return emptyList(); if (!n.opened.add(key(f))) return emptyList()
        val out = ArrayList<String>(); game.record.searched++
        if (quest == Quest.HEIRLOOM && keepsake == (room.roomId to f.id)) out += finish(game)
        Curios.find(Random(n.seed * 9_173L + key(f).hashCode()), game)?.let { out += it }
        // seldom, a camera unit: it is in the thing with whatever else was
        if (Cameras.hidden(Random(n.seed * 5_471L + key(f).hashCode()), game)) { contents(f); n.stash(house, room.roomId, f.id, f.name, room.art.condition, room.art.kind).add(Cameras.ITEM); out += "A camera unit, still boxed." }
        game.feats(); return out
    }
    private fun finish(game: Game): String {
        val n = neighborhood!!; val q = n.quest(house)!!; n.finish(house); game.record.objectives++
        n.bands.reputation = (n.bands.reputation + REPUTE).coerceAtMost(100)
        val prize = Loot.bonus(Random(n.seed * 71L + house.id)); game.stash.add(prize); game.player.gain(XP)
        game.notices += "Objective done at house ${house.number}: ${q.label.lowercase()}. Reputation +$REPUTE, $XP EXP, and a ${prize.name} left in the stash."
        game.feats()
        return "Objective done: ${q.label.lowercase()}."
    }
    /** After a kill: the house may now be clear. */
    fun cleared(game: Game): String? = if (quest == Quest.CLEAR && rooms.all { neighborhood!!.zombies(house, it.roomId, it.art.condition, zombieIds).isEmpty() }) finish(game) else null
    /** After [b] agrees to come to the base. */
    fun joined(b: Band, game: Game): String? { game.record.recruited++; game.feats(); return if (quest == Quest.RESCUE && b === family) finish(game) else null }

    /** What is still in [f], a searchable thing of the current room. */
    fun contents(f: Fixture): List<ItemType> =
        neighborhood?.stash(house, room.roomId, f.id, f.name, room.art.condition, room.art.kind) ?: emptyList()

    /** Moves the [index]th thing in [f] into [bag]; false (and nothing moves) when the bag is full. */
    fun take(f: Fixture, index: Int, bag: Inventory): Boolean {
        val stash = neighborhood?.stash(house, room.roomId, f.id, f.name, room.art.condition, room.art.kind) ?: return false
        val item = stash.getOrNull(index) ?: return false
        if (!bag.add(item)) return false
        stash.removeAt(index); return true
    }

    /** "3 bed, 2 bath - 2 adults, 1 kid": the house's size and who lived in it, which follows from its bedrooms. */
    val summary: String get() {
        val h = plan.household
        fun n(count: Int, one: String, many: String) = "$count ${if (count == 1) one else many}"
        return plan.summary + " - " + n(h.adults, "adult", "adults") + ", " + if (h.kids == 0) "no kids" else n(h.kids, "kid", "kids")
    }
    var index = 0
        private set
    val room get() = rooms[index]
    fun step(by: Int) { index = (index + by + rooms.size) % rooms.size }

    companion object {
        /** The things to search in each look: assets/house_rooms/dots.json, room art id -> dots. */
        fun parseDots(json: String): Map<String, List<Fixture>> =
            (Json.parse(json) as Map<*, *>).entries.associate { (id, list) ->
                id as String to (list as List<*>).map {
                    val d = it as Map<*, *>
                    Fixture(d["id"] as String, d["name"] as String, (d["x"] as Double).toFloat(), (d["y"] as Double).toFloat(), "",
                        emptyList(), (d["stand"] as List<*>?)?.let { s -> Vec2((s[0] as Double).toFloat(), (s[1] as Double).toFloat()) })
                }
            }

        fun states(plan: Plan, seed: Long): Pair<Set<Int>, Set<Int>> {
            val rnd = Random(seed * 131 + 7); val ransacked = HashSet<Int>(); val bloody = HashSet<Int>()
            // One roll for the whole house: it is tidy, ransacked or bloodstained.
            val v = rnd.nextFloat(); val ids = plan.rooms.map { it.id }
            if (v < BLOODY) {
                // A bloodstained house: blood in about half the rooms (one at least), the rest turned over, and at times one left alone.
                for (id in ids) if (rnd.nextFloat() < 0.5f) bloody += id
                if (bloody.isEmpty()) bloody += ids[rnd.nextInt(ids.size)]
                val rest = ids - bloody; ransacked += rest
                if (rest.isNotEmpty() && rnd.nextFloat() < 0.4f) ransacked -= rest[rnd.nextInt(rest.size)]
            } else if (v < BLOODY + RANSACKED) ransacked += ids
            return ransacked to bloody
        }

        /** Null when the house has no plan or none of its rooms has art yet. */
        fun of(n: Neighborhood, house: MapHouse, dots: Map<String, List<Fixture>>, zombieIds: List<String> = emptyList(),
               npcIds: List<String> = emptyList(), rnd: Random = Random.Default): HouseVisit? {
            val plan = n.plan(house) ?: return null
            val seed = n.seed * 1_000_003L + house.id
            val (ransacked, bloody) = states(plan, seed)
            val art = RoomArtCatalog.assign(plan, seed, ransacked, bloody)
            val rooms = plan.rooms.filter { it.id in art }
            val plain = rooms.map { r ->
                val a = art.getValue(r.id); val same = rooms.filter { it.kind == r.kind }
                VisitRoom(r.id, if (r.kind.bedroom) "Bedroom" else r.kind.label, a, dots[a.id].orEmpty())
            }
            if (plain.isEmpty()) return null
            // some houses keep a locked gun cabinet: one closet or cupboard of a bedroom, the living room or the garage
            val cabinet = Loot.cabinetIn(seed, plain.flatMap { r -> r.fixtures.filter { Loot.couldHoldGuns(it.name, r.art.kind) }.map { r.roomId to it.id } })
            val inside = if (cabinet == null) plain else plain.map { r -> if (r.roomId != cabinet.first) r else VisitRoom(r.roomId, r.name, r.art,
                r.fixtures.map { f -> if (f.id != cabinet.second) f else Fixture(f.id, Loot.GUN_CABINET, f.x, f.y, f.note, f.actions, f.stand) }) }
            // Every house has a backyard out the back door.
            // It goes the way of the house: tidy, turned over, or (half the time in a bloodstained house) bloody.
            val yardState = when { bloody.isNotEmpty() -> if (seed % 2L == 0L) RoomState.BLOODY else RoomState.RANSACKED; ransacked.isNotEmpty() -> RoomState.RANSACKED; else -> RoomState.TIDY }
            val yards = RoomArtCatalog.of(RoomKind.YARD, yardState).ifEmpty { RoomArtCatalog.of(RoomKind.YARD) }
            val out = if (yards.isEmpty()) inside else yards[Math.floorMod(seed * 31 + 5, yards.size.toLong()).toInt()].let { a -> inside + VisitRoom(YARD, RoomKind.YARD.label, a, dots[a.id].orEmpty()) }
            // The living keep to rooms the dead are not in: untouched ones first.
            val people = HashMap<Int, Band>()
            // Rooms cleared on an earlier visit may have been found by other zombies since.
            for (r in out) n.refill(house, r.roomId, r.art.condition, zombieIds, rnd)
            if (npcIds.isNotEmpty()) {
                val free = out.filter { n.zombies(house, it.roomId, it.art.condition, zombieIds).isEmpty() }
                fun share(c: RoomState) = out.count { it.art.condition == c } / out.size.toFloat()
                // An emptied house may have new people in it: they come with what they carry, untouched.
                val moved = n.bands.resettle(house.id, rnd)
                val family = n.bands.family(house.id) {
                    if (moved) {
                        val members = Survivors.newcomers(rnd, npcIds); val at = free.randomOrNull(rnd)
                        return@family if (members.isEmpty() || at == null) null else Triple(members, Survivors.loot(rnd, members.size, 1f, 0f, 0f) + Survivors.gear(members), at.roomId)
                    }
                    val r = Random(n.seed * 15_485_863L + house.id * 1_000_003L + 11)
                    val t = share(RoomState.TIDY); val ra = share(RoomState.RANSACKED); val b = share(RoomState.BLOODY)
                    val members = Survivors.family(r, plan.household, t, ra, b, npcIds, n.shelter)
                    val at = (free.filter { it.art.condition == RoomState.TIDY }.ifEmpty { free }).randomOrNull(r)
                    if (members.isEmpty() || at == null) null
                    else Triple(members, Survivors.loot(r, members.size, t, ra, b) + Survivors.gear(members), at.roomId)
                }
                if (family != null) {
                    out.firstOrNull { it.roomId == family.roomId }?.let { people[it.roomId] = family }
                }
                for (b in n.bands.roaming) {
                    if (rnd.nextFloat() >= Survivors.APPEAR) continue
                    val at = free.filter { it.roomId !in people }.randomOrNull(rnd) ?: break
                    people[at.roomId] = b
                }
            }
            val visit = HouseVisit(house, out, plan, n, zombieIds, people)
            // What there is to do here, now that who and what is inside is known.
            if (!n.questDone(house)) {
                val family = people.values.firstOrNull { it.houseId == house.id }?.takeIf { it.mood != Mood.HOSTILE }
                val withThings = out.filter { it.fixtures.isNotEmpty() }
                var q = n.quest(house)
                if (q == Quest.RESCUE && family == null) q = Quest.HEIRLOOM
                if (q == Quest.CLEAR && zombieIds.isNotEmpty() && out.all { n.zombies(house, it.roomId, it.art.condition, zombieIds).isEmpty() }) q = Quest.HEIRLOOM
                if (q == Quest.CLEAR && zombieIds.isEmpty()) q = Quest.HEIRLOOM
                if (q == Quest.HEIRLOOM && withThings.isEmpty()) q = null
                n.request(house, q)
                if (q == Quest.HEIRLOOM) { val r = Random(n.seed * 4_441L + house.id); val room = withThings[r.nextInt(withThings.size)]
                    visit.keepsake = room.roomId to room.fixtures[r.nextInt(room.fixtures.size)].id }
                if (q == Quest.RESCUE) visit.family = family
            }
            return visit
        }

        const val LOCKED = 0.2f
        const val SEARCH = 0.12f
        const val FIGHT = 0.3f
        const val FORCE = 0.6f
        const val MISS = 0.25f
        const val AFTER = 0.3f
        const val DRAIN = 0.012f
        const val REPUTE = 3
        const val XP = 40
        /** The room id the backyard goes by: it is not in the floor plan. */
        const val YARD = 1000
        const val BLOODY = 0.06f
        const val RANSACKED = 0.2f
    }
}
