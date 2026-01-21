#!/usr/bin/env python3
"""
Optimize bot constants using fuzzy binary search with early stopping.
Tests one constant at a time against a baseline version.
"""

import json
import math
import os
import re
import shutil
import subprocess
import sys
import time
from argparse import ArgumentParser
from collections import Counter
from dataclasses import dataclass, field
from datetime import datetime
from multiprocessing.pool import ThreadPool
from pathlib import Path
from typing import Optional

from rich.console import Console
from rich.table import Table

NUM_THREADS = 8
gradle_command = "gradlew.bat" if os.name == "nt" else "gradlew"


@dataclass
class Match:
    map: str
    reverse: bool
    player1_wins: bool
    win_condition: str

    @property
    def win_condition_short(self) -> str:
        return {
            "The winning team destroyed all of the enemy team's rat kings.": "Exterminated",
            "The winning team had more points at the end of the game.": "Points",
            "The winning team won on tiebreakers (more cheese).": "T Cheese",
            "The winning team won on tiebreakers (more robots alive).": "T Robots",
            "The winning team won arbitrarily (coin flip).": "T Coin Flip",
            "Other team has resigned. Congrats on scaring them I guess...": "Resignation",
        }.get(self.win_condition, self.win_condition)


@dataclass
class TestResult:
    constant_name: str
    constant_value: int
    wins: int
    losses: int
    win_maps: int
    draw_maps: int
    lose_maps: int
    win_rate: float
    wins_by_condition: dict = field(default_factory=dict)
    early_stopped: bool = False
    matches: list[Match] = field(default_factory=list)


@dataclass
class ConstantConfig:
    name: str
    values: list[int]


def load_config(config_path: Path) -> list[ConstantConfig]:
    """Load constant optimization configuration from JSON file."""
    with open(config_path, 'r') as f:
        config_data = json.load(f)

    constants = []
    for const_name, values in config_data.items():
        constants.append(ConstantConfig(name=const_name, values=values))

    return constants


def run_match(player1: str, player2: str, map_name: str, reverse: bool, timestamp: str) -> Match:
    """Run a single match between two players."""
    p1 = player1 if not reverse else player2
    p2 = player2 if not reverse else player1

    replay_name = f"replays/opt-{timestamp}-{p1}-vs-{p2}-on-{map_name}.bc26"

    process = subprocess.run(
        [
            str(Path(__file__).parent.parent / gradle_command),
            "run",
            "-x",
            "unpackClient",
            f"-PteamA={p1}",
            f"-PteamB={p2}",
            f"-Pmaps={map_name}",
            f"-PreplayPath={replay_name}",
        ],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        cwd=str(Path(__file__).parent.parent),
    )
    stdout = process.stdout.decode("utf-8")

    if process.returncode != 0:
        print(f"Gradle exited with status code {process.returncode}")
        print(stdout)
        sys.exit(process.returncode)

    lines = stdout.splitlines()

    winner_line = next(line for line in lines if ") wins (" in line)
    player1_wins = "(A)" in winner_line

    win_condition_line = next(line for line in lines if line.startswith("[server] Reason: "))
    win_condition = win_condition_line.split(": ", 1)[1]

    return Match(map_name, reverse, player1_wins, win_condition)


def test_constant_value(
    baseline_player: str,
    test_player: str,
    constant_name: str,
    constant_value: int,
    maps: list[str],
    timestamp: str,
    early_stop_threshold: int,
    console: Console
) -> TestResult:
    """Test a specific constant value against baseline."""

    console.print(f"\n[bold cyan]Testing {constant_name} = {constant_value}[/bold cyan]")

    # Update the constant in the test player
    update_constant_in_player(test_player, constant_name, constant_value)

    matches = []
    wins = 0
    losses = 0
    maps_lost_both_ways = 0
    early_stopped = False
    wins_by_condition = {}

    # Test each map
    for map_name in maps:
        map_wins = 0
        map_losses = 0

        # Test both directions
        for reverse in [False, True]:
            match = run_match(baseline_player, test_player, map_name, reverse, timestamp)
            matches.append(match)

            # Check who won (test_player is player2 in baseline vs test)
            test_player_wins = (match.player1_wins and reverse) or (not match.player1_wins and not reverse)

            if test_player_wins:
                wins += 1
                map_wins += 1
                # Track win conditions
                condition = match.win_condition_short
                wins_by_condition[condition] = wins_by_condition.get(condition, 0) + 1
            else:
                losses += 1
                map_losses += 1

            console.print(
                f"  {map_name} ({'reversed' if reverse else 'normal'}): "
                f"[{'green' if test_player_wins else 'red'}]{'WIN' if test_player_wins else 'LOSS'}[/] "
                f"({match.win_condition_short})"
            )

        # Check if we lost both ways on this map
        if map_losses == 2:
            maps_lost_both_ways += 1
            console.print(f"  [red]Lost both ways on {map_name}[/red]")

            # Early stopping check
            if maps_lost_both_ways >= early_stop_threshold:
                console.print(f"[yellow]Early stopping: lost both ways on {maps_lost_both_ways} maps[/yellow]")
                early_stopped = True
                break

    # Calculate statistics
    total_matches = len(matches)
    win_rate = wins / total_matches if total_matches > 0 else 0.0

    # Count map results
    win_maps = 0
    draw_maps = 0
    lose_maps = 0

    maps_tested = set(m.map for m in matches)
    for map_name in maps_tested:
        map_wins = sum(1 for m in matches if m.map == map_name and
                      ((m.player1_wins and m.reverse) or (not m.player1_wins and not m.reverse)))
        if map_wins == 2:
            win_maps += 1
        elif map_wins == 1:
            draw_maps += 1
        else:
            lose_maps += 1

    result = TestResult(
        constant_name=constant_name,
        constant_value=constant_value,
        wins=wins,
        losses=losses,
        win_maps=win_maps,
        draw_maps=draw_maps,
        lose_maps=lose_maps,
        win_rate=win_rate,
        wins_by_condition=wins_by_condition,
        early_stopped=early_stopped,
        matches=matches
    )

    console.print(
        f"Result: [green]{wins}[/green]/[red]{losses}[/red] "
        f"({win_rate*100:.1f}% win rate) - "
        f"Maps: [green]{win_maps}W[/green]/[yellow]{draw_maps}D[/yellow]/[red]{lose_maps}L[/red]"
    )

    return result


def update_constant_in_player(player_name: str, constant_name: str, value: int) -> None:
    """Update a constant value in the player's Constants.java file."""
    constants_file = Path(__file__).parent.parent / "src" / player_name / "Constants.java"

    content = constants_file.read_text(encoding="utf-8")

    # Match pattern: "public final static int CONSTANT_NAME = VALUE;"
    pattern = rf"(public\s+final\s+static\s+int\s+{constant_name}\s*=\s*)\d+(\s*;)"
    replacement = rf"\g<1>{value}\g<2>"

    new_content = re.sub(pattern, replacement, content)

    if new_content == content:
        raise ValueError(f"Could not find constant {constant_name} in {constants_file}")

    constants_file.write_text(new_content, encoding="utf-8")


def get_constant_value(player_name: str, constant_name: str) -> int:
    """Get the current value of a constant from the player's Constants.java file."""
    constants_file = Path(__file__).parent.parent / "src" / player_name / "Constants.java"

    content = constants_file.read_text(encoding="utf-8")

    pattern = rf"public\s+final\s+static\s+int\s+{constant_name}\s*=\s*(\d+)\s*;"
    match = re.search(pattern, content)

    if not match:
        raise ValueError(f"Could not find constant {constant_name} in {constants_file}")

    return int(match.group(1))


def duplicate_player(source: str, target: str) -> None:
    """Duplicate a player directory."""
    source_dir = Path(__file__).parent.parent / "src" / source
    target_dir = Path(__file__).parent.parent / "src" / target

    if target_dir.exists():
        shutil.rmtree(target_dir)

    shutil.copytree(source_dir, target_dir)

    # Update package names
    for file in target_dir.rglob("*.java"):
        content = file.read_text(encoding="utf-8")
        content = content.replace(f"package {source}", f"package {target}")
        content = content.replace(f"import {source}", f"import {target}")
        content = content.replace(f"import static {source}", f"import static {target}")
        file.write_text(content, encoding="utf-8")


def save_results_table(results: dict, output_path: Path) -> None:
    """Save optimization results in a human-readable table format."""
    with open(output_path, 'w', encoding='utf-8') as f:
        f.write("=" * 100 + "\n")
        f.write(f"CONSTANT OPTIMIZATION RESULTS\n")
        f.write("=" * 100 + "\n")
        f.write(f"Player: {results['player']}\n")
        f.write(f"Timestamp: {results['timestamp']}\n")
        f.write(f"Mode: {'Mini (12 maps)' if results['mini_mode'] else f'Full ({len(results["maps"])} maps)'}\n")
        f.write(f"Early Stop Threshold: {results['early_stop_threshold']} maps\n")
        if results.get('total_elapsed_time'):
            f.write(f"Total Time: {format_time(results['total_elapsed_time'])}\n")
        f.write("=" * 100 + "\n\n")

        for const_name, const_data in results['constants'].items():
            f.write("\n" + "=" * 100 + "\n")
            f.write(f"CONSTANT: {const_name}\n")
            f.write("=" * 100 + "\n")
            f.write(f"Baseline Value: {const_data['baseline_value']}\n")
            f.write(f"Best Tested Value: {const_data['best_value']}\n")
            f.write(f"Recommended Value: {const_data['recommended_value']}")
            if const_data['recommended_value'] != const_data['baseline_value']:
                f.write(f"  ← RECOMMENDED CHANGE from {const_data['baseline_value']}")
            f.write("\n\n")

            # Table header
            f.write("-" * 120 + "\n")
            f.write(f"{'Value':>8} | {'W/L':^10} | {'Win %':>7} | {'Maps W/D/L':^12} | {'Exterm':>7} | {'Points':>7} | {'Time':>8} | {'Status':^20}\n")
            f.write("-" * 120 + "\n")

            # Table rows
            for r in const_data['results']:
                star = "★" if r['is_best'] else " "
                value_str = f"{r['value']:>7}{star}"

                wl = f"{r['wins']}/{r['losses']}"
                win_pct = f"{r['win_rate']*100:.1f}%"
                maps_str = f"{r['win_maps']}/{r['draw_maps']}/{r['lose_maps']}"

                # Get win condition counts
                exterm = r['wins_by_condition'].get('Exterminated', 0)
                points = r['wins_by_condition'].get('Points', 0)

                time_str = format_time(r['elapsed_time'])

                status_parts = []
                if r['value'] == const_data['baseline_value']:
                    status_parts.append("baseline")
                if r['is_best']:
                    status_parts.append("BEST")
                if r['early_stopped']:
                    status_parts.append("early stop")
                status = ", ".join(status_parts) if status_parts else ""

                f.write(f"{value_str:>8} | {wl:^10} | {win_pct:>7} | {maps_str:^12} | {exterm:>7} | {points:>7} | {time_str:>8} | {status:^20}\n")

            f.write("-" * 120 + "\n")

        # Final summary
        f.write("\n\n" + "=" * 100 + "\n")
        f.write("FINAL RECOMMENDATIONS\n")
        f.write("=" * 100 + "\n")

        has_changes = False
        for const_name, const_data in results['constants'].items():
            baseline = const_data['baseline_value']
            recommended = const_data['recommended_value']

            if recommended != baseline:
                f.write(f"✓ {const_name:40s}: {baseline:>5} → {recommended:<5}\n")
                has_changes = True
            else:
                f.write(f"○ {const_name:40s}: {baseline:>5} (no change)\n")

        if not has_changes:
            f.write("\nNo changes recommended - baseline values are optimal!\n")

        f.write("=" * 100 + "\n")


def format_time(seconds: float) -> str:
    """Format seconds into human-readable time string."""
    if seconds < 60:
        return f"{seconds:.1f}s"
    elif seconds < 3600:
        minutes = int(seconds // 60)
        secs = seconds % 60
        return f"{minutes}m {secs:.0f}s"
    else:
        hours = int(seconds // 3600)
        minutes = int((seconds % 3600) // 60)
        return f"{hours}h {minutes}m"


def main() -> None:
    parser = ArgumentParser(description="Optimize bot constants using fuzzy binary search.")
    parser.add_argument("player", type=str, help="name of the player to optimize")
    parser.add_argument("--config", type=str, default="constants_config.json",
                       help="path to configuration file (default: constants_config.json)")
    parser.add_argument("--mini", action="store_true",
                       help="test on 12 maps instead of all maps")
    parser.add_argument("--early-stop", type=int, default=2,
                       help="early stop threshold: stop if new bot loses both ways on N maps (default: 2)")
    parser.add_argument("--output", type=str, default=None,
                       help="output file for results (default: optimization_results_TIMESTAMP.txt)")
    parser.add_argument("--constant", type=str, default=None,
                       help="test only this specific constant (e.g., --constant MAX_RAT_SPAWNS)")

    args = parser.parse_args()

    console = Console(highlight=False)
    timestamp = datetime.now().strftime("%Y-%m-%d_%H-%M-%S")

    # Define maps
    default_maps = ["DefaultSmall", "DefaultMedium", "DefaultLarge"]

    sprint1_maps = [
        "cheeseguardians", "evileye", "cheesefarm", "rift", "ZeroDay", "pipes",
        "Nofreecheese", "wallsofparadis", "dirtpassageway", "trapped", "Meow",
        "arrows", "starvation", "keepout", "dirtfulcat", "popthecork",
        "sittingducks", "thunderdome"
    ]

    sprint2_maps = [
        "5t4rv4t10n_1337", "EscapeTheNight", "TheHeist", "averyfineline",
        "averystrangespace", "canyoudig", "cheesebottles", "closeup",
        "corridorofdoomanddespair", "hatefullattice", "jail", "knifefight",
        "mercifullattice", "minimaze", "peaceinourtime", "safelycontained",
        "streetsofnewyork", "tiny", "toomuchcheese", "uneruesansfin",
        "whatsthecatdoin", "whereisthecheese"
    ]

    if args.mini:
        # Select 12 representative maps
        maps = [
            "DefaultSmall", "DefaultMedium", "DefaultLarge",
            "cheeseguardians", "evileye", "cheesefarm",
            "rift", "ZeroDay", "pipes",
            "Nofreecheese", "wallsofparadis", "dirtpassageway"
        ]
        console.print(f"[cyan]Using mini map set: 12 maps[/cyan]")
    else:
        maps = default_maps + sprint1_maps + sprint2_maps
        console.print(f"[cyan]Using full map set: {len(maps)} maps[/cyan]")

    # Load configuration
    config_path = Path(args.config)
    if not config_path.exists():
        console.print(f"[red]Configuration file not found: {config_path}[/red]")
        console.print("[yellow]Creating example configuration file...[/yellow]")

        example_config = {
            "MIN_CHEESE_RETURN": [40, 50, 60, 70, 80],
            "RAT_KING_HURT_HP": [100, 125, 150, 175, 200],
            "MAX_RAT_SPAWNS": [12, 14, 16, 18, 20]
        }

        with open(config_path, 'w') as f:
            json.dump(example_config, f, indent=2)

        console.print(f"[green]Created example config at {config_path}[/green]")
        console.print("[yellow]Please edit this file and run again.[/yellow]")
        return

    constants = load_config(config_path)

    # Filter to specific constant if requested
    if args.constant:
        constants = [c for c in constants if c.name == args.constant]
        if not constants:
            console.print(f"[red]Constant '{args.constant}' not found in configuration file[/red]")
            console.print(f"[yellow]Available constants: {', '.join(c.name for c in load_config(config_path))}[/yellow]")
            return
        console.print(f"[cyan]Testing only: {args.constant}[/cyan]")

    console.print(f"[green]Loaded {len(constants)} constant(s) to optimize[/green]")

    # Create baseline and test players
    baseline_player = f"{args.player}_baseline"
    test_player = f"{args.player}_test"

    console.print(f"\n[bold]Duplicating {args.player} to {baseline_player} and {test_player}[/bold]")
    duplicate_player(args.player, baseline_player)
    duplicate_player(args.player, test_player)

    # Store all results
    all_results = {
        "timestamp": timestamp,
        "player": args.player,
        "maps": maps,
        "mini_mode": args.mini,
        "early_stop_threshold": args.early_stop,
        "constants": {}
    }

    # Prepare output file
    output_file = args.output or f"optimization_results_{timestamp}.txt"
    output_path = Path(__file__).parent.parent / output_file

    total_start_time = time.time()

    # Optimize each constant
    for const_config in constants:
        const_name = const_config.name

        console.print(f"\n[bold magenta]{'='*80}[/bold magenta]")
        console.print(f"[bold magenta]Optimizing constant: {const_name}[/bold magenta]")
        console.print(f"[bold magenta]{'='*80}[/bold magenta]")

        # Get baseline value
        baseline_value = get_constant_value(baseline_player, const_name)
        console.print(f"Baseline value: {baseline_value}")
        console.print(f"Testing values: {const_config.values}")

        # Test each value
        const_results = []
        for value in const_config.values:
            start_time = time.time()
            result = test_constant_value(
                baseline_player,
                test_player,
                const_name,
                value,
                maps,
                timestamp,
                args.early_stop,
                console
            )
            elapsed = time.time() - start_time

            const_results.append({
                "value": value,
                "wins": result.wins,
                "losses": result.losses,
                "win_rate": result.win_rate,
                "win_maps": result.win_maps,
                "draw_maps": result.draw_maps,
                "lose_maps": result.lose_maps,
                "wins_by_condition": result.wins_by_condition,
                "early_stopped": result.early_stopped,
                "elapsed_time": elapsed
            })

        # Find best value (highest win rate, then most wins)
        best_result = max(const_results, key=lambda r: (r["win_rate"], r["wins"]))
        best_value = best_result["value"]

        # Get baseline result if it was tested
        baseline_result = next((r for r in const_results if r["value"] == baseline_value), None)

        # Determine the recommended value
        # If baseline was tested: use its actual win rate
        # If baseline was NOT tested: assume 50% win rate (fair for head-to-head)
        baseline_win_rate = baseline_result["win_rate"] if baseline_result else 0.5

        # Only recommend change if best tested value beats baseline (or assumed 50%)
        if best_result["win_rate"] > baseline_win_rate:
            recommended_value = best_value
        else:
            recommended_value = baseline_value

        # Mark best result with star (highest win rate among tested values)
        for r in const_results:
            r["is_best"] = (r["value"] == best_value)
            if r["is_best"]:
                r["★"] = "BEST"

        all_results["constants"][const_name] = {
            "baseline_value": baseline_value,
            "best_value": best_value,
            "recommended_value": recommended_value,
            "results": const_results
        }

        # Save results after each constant completes
        save_results_table(all_results, output_path)
        console.print(f"\n[dim]Results saved to {output_path}[/dim]")

        # Print summary table
        table = Table(title=f"Results for {const_name}")
        table.add_column("Value", style="bold")
        table.add_column("W/L")
        table.add_column("Win Rate")
        table.add_column("Maps (W/D/L)")
        table.add_column("Exterm")
        table.add_column("Points")
        table.add_column("Time")
        table.add_column("Status")

        for r in const_results:
            is_best = r["is_best"]
            is_baseline = r["value"] == baseline_value

            value_str = str(r["value"])
            if is_baseline:
                value_str += " (baseline)"

            status = ""
            if is_best:
                status = "★ BEST"
            if r["early_stopped"]:
                status = status + " [yellow](early stop)[/yellow]" if status else "[yellow]early stop[/yellow]"

            row_style = "bold green" if is_best else None

            # Get win condition counts
            exterm = r['wins_by_condition'].get('Exterminated', 0)
            points = r['wins_by_condition'].get('Points', 0)

            table.add_row(
                value_str,
                f"[green]{r['wins']}[/green]/[red]{r['losses']}[/red]",
                f"{r['win_rate']*100:.1f}%",
                f"[green]{r['win_maps']}[/green]/[yellow]{r['draw_maps']}[/yellow]/[red]{r['lose_maps']}[/red]",
                str(exterm),
                str(points),
                format_time(r["elapsed_time"]),
                status,
                style=row_style
            )

        console.print()
        console.print(table)

        if recommended_value != baseline_value:
            console.print(f"\n[bold green]Recommendation: Change {const_name} from {baseline_value} to {recommended_value}[/bold green]")
            if not baseline_result:
                console.print(f"[dim](Baseline {baseline_value} not tested, assumed 50% win rate)[/dim]")
        else:
            console.print(f"\n[bold yellow]Recommendation: Keep {const_name} at {baseline_value}[/bold yellow]")
            if best_value != baseline_value:
                if baseline_result:
                    console.print(f"[dim](Best tested value {best_value} with {best_result['win_rate']*100:.1f}% does not beat baseline {baseline_result['win_rate']*100:.1f}%)[/dim]")
                else:
                    console.print(f"[dim](Best tested value {best_value} with {best_result['win_rate']*100:.1f}% does not beat assumed baseline 50.0%)[/dim]")

    total_elapsed = time.time() - total_start_time
    all_results["total_elapsed_time"] = total_elapsed

    # Final save with total time
    save_results_table(all_results, output_path)

    console.print(f"\n[bold green]Optimization complete![/bold green]")
    console.print(f"Total time: {format_time(total_elapsed)}")
    console.print(f"Results saved to: {output_path}")

    # Print final summary
    console.print(f"\n[bold]Final Recommendations:[/bold]")
    for const_name, const_data in all_results["constants"].items():
        baseline = const_data["baseline_value"]
        recommended = const_data["recommended_value"]

        if recommended != baseline:
            console.print(f"  [green]✓[/green] {const_name}: {baseline} → {recommended}")
        else:
            console.print(f"  [yellow]○[/yellow] {const_name}: {baseline} (no change)")


if __name__ == "__main__":
    main()
