import os
import json
import random
import requests
import sys
from argparse import ArgumentParser
from pathlib import Path
from dotenv import load_dotenv

load_dotenv()

USERNAME = os.getenv("BATTLECODE_USERNAME")
PASSWORD = os.getenv("BATTLECODE_PASSWORD")
TOKEN_URL = "https://api.battlecode.org/api/token/"
VERIFY_URL = "https://api.battlecode.org/api/token/verify/"
DATA_URL = "https://api.battlecode.org/api/team/bc26/t/?ordering=-rating%2Cname"
SCRIMMAGE_URL = "https://api.battlecode.org/api/compete/bc26/request/"
TEAM_NAME = "Goobie Woobies"

maps = [
    # Default
    # "DefaultSmall",
    # "DefaultMedium",
    # "DefaultLarge",
    # "cheeseguardians",
    # "evileye",

    # Sprint 1
    "cheesefarm",
    "rift",
    "ZeroDay",
    "pipes",
    "Nofreecheese",
    "wallsofparadis",
    "dirtpassageway",
    "trapped",
    "Meow",
    "arrows",
    "starvation",
    "keepout",
    "dirtfulcat",
    "popthecork",
    "sittingducks",
    "thunderdome",

    # Sprint 2
    "5t4rv4t10n_1337",
    "EscapeTheNight",
    "TheHeist",
    "averyfineline",
    "averystrangespace",
    "canyoudig",
    "cheesebottles",
    "closeup",
    "corridorofdoomanddespair",
    "hatefullattice",
    "jail",
    "knifefight",
    "mercifullattice",
    "minimaze",
    "peaceinourtime",
    "safelycontained",
    "streetsofnewyork",
    "tiny",
    "toomuchcheese",
    "uneruesansfin",
    "whatsthecatdoin",
    "whereisthecheese",
]


def load_last_maps() -> list[str] | None:
    last_maps_file = Path(__file__).parent.parent / "last_maps"
    if last_maps_file.exists():
        try:
            with open(last_maps_file, "r") as f:
                data = json.load(f)
                loaded_maps = data.get("maps", [])
                if len(loaded_maps) != 10:
                    print(f"Error: last_maps file must contain exactly 10 maps, but found {len(loaded_maps)} maps.")
                    sys.exit(1)
                return loaded_maps
        except (json.JSONDecodeError, IOError):
            return None
    return None


def save_last_maps(maps: list[str]) -> None:
    last_maps_file = Path(__file__).parent.parent / "last_maps"
    try:
        with open(last_maps_file, "w") as f:
            json.dump({"maps": maps}, f)
    except IOError:
        pass


def get_tokens():
    """Authenticate with the API and retrieve access and refresh tokens."""
    payload = {"username": USERNAME, "password": PASSWORD}
    try:
        response = requests.post(TOKEN_URL, json=payload)
        response.raise_for_status()
        tokens = response.json()
        print("Tokens retrieved successfully!")
        return tokens.get("access"), tokens.get("refresh")
    except requests.exceptions.RequestException as e:
        print(f"Failed to retrieve tokens. Error: {e}")
        return None, None


def verify_token(refresh_token):
    """Verify the validity of the refresh token."""
    payload = {"token": refresh_token}
    try:
        response = requests.post(VERIFY_URL, json=payload)
        response.raise_for_status()
        print("Token is valid!")
        return True
    except requests.exceptions.RequestException as e:
        print(f"Token verification failed. Error: {e}")
        return False


def fetch_team_profile(team_name):
    currURL = DATA_URL
    while currURL:
        response = requests.get(currURL)
        if response.status_code != 200:
            return None
        json_data = response.json()
        for teamInfo in json_data.get("results", []):
            if teamInfo.get("name") == team_name:
                profile = teamInfo.get("profile") or {}
                return {
                    "id": teamInfo.get("id"),
                    "rating": profile.get("rating"),
                    "name": teamInfo.get("name"),
                }
        currURL = json_data.get("next")
    return None


def update_unranked_accepting_teams_json():
    """Fetch team data and create a JSON file of teams that auto-accept unranked matches."""
    currURL = DATA_URL
    teams_data = {}

    while currURL:
        response = requests.get(currURL)
        if response.status_code != 200:
            print(f"Failed to fetch data from {currURL}. HTTP Status Code: {response.status_code}")
            break

        json_data = response.json()
        for teamInfo in json_data.get("results", []):
            if teamInfo["profile"]["auto_accept_reject_unranked"] == "A":
                teams_data[teamInfo["name"]] = {"id": teamInfo["id"], "rating": teamInfo["profile"]["rating"]}

        currURL = json_data.get("next")

    sorted_teams_data = dict(sorted(teams_data.items(), key=lambda item: (-item[1]["rating"], item[0])))

    with open("unranked_accepted_teams_rating.json", "w") as json_file:
        json.dump(sorted_teams_data, json_file, indent=2)

    print("Data successfully saved to 'unranked_accepted_teams_rating.json'!")


def get_teams_to_test(mode):
    """Load team data and select teams. Prefers teams above, fills with teams below if needed."""
    try:
        with open("unranked_accepted_teams_rating.json", "r") as json_file:
            team_data = json.load(json_file)

        sorted_teams = sorted(team_data.items(), key=lambda item: (-item[1]["rating"], item[0]))

        count = 5 if mode == "half" else 10

        team_index = next((i for i, team in enumerate(sorted_teams) if team[0] == TEAM_NAME), None)
        if team_index is not None:
            # Get teams above us
            start_index = max(0, team_index - count)
            higher_teams = sorted_teams[start_index:team_index]

            # If not enough teams above, also get teams below
            needed = count - len(higher_teams)
            if needed > 0:
                lower_teams = sorted_teams[team_index + 1:team_index + 1 + needed]
                all_teams = higher_teams + lower_teams
            else:
                all_teams = higher_teams

            return [{"name": team[0], **team[1]} for team in all_teams]

        my_profile = fetch_team_profile(TEAM_NAME)
        if not my_profile or my_profile.get("rating") is None:
            print(f"Team '{TEAM_NAME}' not found in ladder data.")
            return []

        my_rating = my_profile["rating"]

        # Get teams above us
        higher_teams = [
            team for team in sorted_teams
            if team[1].get("rating") is not None and team[1]["rating"] > my_rating
        ]
        higher_teams = sorted(higher_teams, key=lambda team: (team[1]["rating"] - my_rating, team[0]))
        higher_teams = higher_teams[:count]

        # If not enough teams above, also get teams below
        needed = count - len(higher_teams)
        if needed > 0:
            lower_teams = [
                team for team in sorted_teams
                if team[1].get("rating") is not None and team[1]["rating"] < my_rating
            ]
            lower_teams = sorted(lower_teams, key=lambda team: (my_rating - team[1]["rating"], team[0]))
            lower_teams = lower_teams[:needed]
            all_teams = higher_teams + lower_teams
        else:
            all_teams = higher_teams

        return [{"name": team[0], **team[1]} for team in all_teams]

    except FileNotFoundError:
        print("The file 'unranked_accepted_teams_rating.json' was not found. Run the script to update it first.")
        return []

    except json.JSONDecodeError:
        print("Failed to decode JSON. Ensure the file is formatted correctly.")
        return []


def send_scrimmage_requests(access_token, teams_to_test, selected_maps):
    """Send two scrimmage requests (with player_order '+' and '-') for each team."""
    headers = {
        "Authorization": f"Bearer {access_token}",
        "Content-Type": "application/json",
        "Accept": "*/*",
        "User-Agent": "Mozilla/5.0",
    }

    print(f"Selected maps for scrimmages: {selected_maps}")

    for team in teams_to_test:
        for player_order in ["+", "-"]:
            payload = {"is_ranked": False, "requested_to": team["id"], "player_order": player_order,
                       "map_names": selected_maps}
            try:
                response = requests.post(SCRIMMAGE_URL, json=payload, headers=headers)
                if response.status_code == 201:
                    print(
                        f"Successfully requested scrimmage against {team['name']} (ID: {team['id']}, Order: {player_order}).")
                else:
                    print(
                        f"Failed to request scrimmage against {team['name']} (ID: {team['id']}, Order: {player_order}). Status Code: {response.status_code}")
                    try:
                        error_detail = response.json()
                        print(f"  Error details: {error_detail}")
                    except:
                        print(f"  Response text: {response.text}")
            except requests.exceptions.RequestException as e:
                print(
                    f"Error while sending scrimmage request to {team['name']} (ID: {team['id']}, Order: {player_order}): {e}")
        # payload = {"is_ranked": False, "requested_to": team["id"], "player_order": "?", "map_names": selected_maps}
        # try:
        #     response = requests.post(SCRIMMAGE_URL, json=payload, headers=headers)
        #     if response.status_code == 201:
        #         print(
        #             f"Successfully requested scrimmage against {team['name']} (ID: {team['id']}) (Rating: {team['rating']})")
        #     else:
        #         print(
        #             f"Failed to request scrimmage against {team['name']} (ID: {team['id']}). Status Code: {response.status_code}")
        # except requests.exceptions.RequestException as e:
        #     print(
        #         f"Error while sending scrimmage request to {team['name']} (ID: {team['id']}): {e}")


def main():
    parser = ArgumentParser(description="Compare bots online via scrimmages.")
    parser.add_argument("mode", choices=["half", "full", "best"], help="half (5 teams), full (10 teams), or best (top 5 teams)")
    parser.add_argument("--use_prev_maps", action="store_true", help="use the last set of maps from last_maps file")

    args = parser.parse_args()
    mode = args.mode

    last_maps = load_last_maps() if args.use_prev_maps or mode in ["half", "full"] else None

    if args.use_prev_maps:
        if last_maps:
            selected_maps = last_maps
        else:
            print("Warning: --use_prev_maps specified but no last_maps file found. Using random maps.")
            selected_maps = random.sample(maps, 10)
    else:
        selected_maps = random.sample(maps, 10)
        save_last_maps(selected_maps)

    access_token, refresh_token = get_tokens()
    if not refresh_token or not verify_token(refresh_token):
        print("Authentication or token verification failed. Exiting.")
        return

    update_unranked_accepting_teams_json()

    my_profile = fetch_team_profile(TEAM_NAME)
    if my_profile and my_profile.get("rating") is not None:
        print(f"{TEAM_NAME} ladder rating: {my_profile['rating']}")

    if mode == "best":
        # Get top 5 teams on the ladder
        try:
            with open("unranked_accepted_teams_rating.json", "r") as json_file:
                team_data = json.load(json_file)

            sorted_teams = sorted(team_data.items(), key=lambda item: (-item[1]["rating"], item[0]))
            # Filter out our own team and take top 5
            top_teams = [team for team in sorted_teams if team[0] != TEAM_NAME][:5]
            teams_to_test = [{"name": team[0], **team[1]} for team in top_teams]
        except (FileNotFoundError, json.JSONDecodeError):
            print("Error loading team data for --best mode.")
            return
    else:
        teams_to_test = get_teams_to_test(mode)

    if teams_to_test:
        print(f"Scrimming {len(teams_to_test)} teams:")
        for team in teams_to_test:
            print(f"Name: {team['name']}, ID: {team['id']}, Rating: {team['rating']}")

        send_scrimmage_requests(access_token, teams_to_test, selected_maps)


if __name__ == "__main__":
    main()
