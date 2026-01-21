# Constant Optimization Script

This script optimizes your bot's constants by testing different values against a baseline version.

## Features

- **One constant at a time**: Tests each constant independently for clear results
- **Early stopping**: Stops testing a value if it loses both ways on N maps (configurable, default: 2)
- **Fuzzy binary search**: Test multiple values per constant
- **Multi-threaded**: Uses 8 threads for fast execution
- **Rich output**: Beautiful terminal output with color-coded results
- **Human-readable table results**: Results saved as formatted tables with best values marked with ★
- **Mini mode**: Test on 12 maps for faster iteration

## Usage

### Basic Usage

```bash
python scripts/optimize_constants.py v35_CatsLookinUntouchable
```

This will:
1. Create `v35_CatsLookinUntouchable_baseline` (unchanged copy)
2. Create `v35_CatsLookinUntouchable_test` (version to modify)
3. Test each constant value from `constants_config.json`
4. Save results to `optimization_results_YYYY-MM-DD_HH-MM-SS.txt`
5. Update the results file after each constant completes (so you can check progress)

### Mini Mode (Faster Testing)

```bash
python scripts/optimize_constants.py v35_CatsLookinUntouchable --mini
```

Tests on only 12 representative maps instead of all maps (~3x faster).

### Custom Configuration

```bash
python scripts/optimize_constants.py v35_CatsLookinUntouchable --config my_constants.json
```

### Custom Early Stop Threshold

```bash
python scripts/optimize_constants.py v35_CatsLookinUntouchable --early-stop 3
```

Stop testing a value if it loses both ways on 3 or more maps (instead of default 2).

### Custom Output File

```bash
python scripts/optimize_constants.py v35_CatsLookinUntouchable --output my_results.txt
```

### Test a Specific Constant

```bash
python scripts/optimize_constants.py v35_CatsLookinUntouchable --constant MAX_RAT_SPAWNS
```

This will test only `MAX_RAT_SPAWNS` instead of all constants in the config file. Great for quick iteration on a single constant.

### Combine Options

```bash
python scripts/optimize_constants.py v35_CatsLookinUntouchable --mini --constant MAX_RAT_SPAWNS
```

Test only `MAX_RAT_SPAWNS` on 12 maps for very fast iteration.

## Configuration File Format

Edit `constants_config.json` to specify which constants to optimize and what values to test:

```json
{
  "MIN_CHEESE_RETURN": [40, 50, 60, 70, 80],
  "RAT_KING_HURT_HP": [100, 125, 150, 175, 200],
  "MAX_RAT_SPAWNS": [12, 14, 16, 18, 20]
}
```

- Each key is a constant name (must match exactly in Constants.java)
- Each value is an array of values to test
- Constants are tested in order (top to bottom)
- One constant at a time to avoid interaction effects

## Results File Format

The output file contains human-readable tables with all test results:

```
====================================================================================================
CONSTANT OPTIMIZATION RESULTS
====================================================================================================
Player: v35_CatsLookinUntouchable
Timestamp: 2026-01-21_14-30-00
Mode: Mini (12 maps)
Early Stop Threshold: 2 maps
Total Time: 57m 43s
====================================================================================================


====================================================================================================
CONSTANT: MIN_CHEESE_RETURN
====================================================================================================
Baseline Value: 60
Best Value: 70  ← RECOMMENDED CHANGE from 60

------------------------------------------------------------------------------------------------------------------------
   Value |    W/L     | Win %   | Maps W/D/L   | Exterm  | Points  |     Time | Status              
------------------------------------------------------------------------------------------------------------------------
      40 |   18/30    |  37.5%  |   6/6/12     |      12 |       6 |   4m 23s | early stop          
      50 |   22/26    |  45.8%  |   8/8/8      |      15 |       7 |   5m 12s |                     
      60 |   24/24    |  50.0%  |  10/4/10     |      16 |       8 |   5m 45s | baseline            
     70★ |   28/20    |  58.3%  |  12/4/8      |      19 |       9 |   5m 38s | BEST                
      80 |   26/22    |  54.2%  |  11/4/9      |      17 |       9 |   5m 41s |                     
------------------------------------------------------------------------------------------------------------------------


====================================================================================================
FINAL RECOMMENDATIONS
====================================================================================================
✓ MIN_CHEESE_RETURN                         :    60 → 70   
○ RAT_KING_HURT_HP                          :   150 (no change)
✓ MAX_RAT_SPAWNS                            :    16 → 18   
====================================================================================================
```

Best values are marked with ★ for easy identification. The file updates after each constant finishes, so you can monitor progress during long runs.

**Columns explained:**
- **Value**: The constant value being tested (★ marks the best performer)
- **W/L**: Total wins/losses across all maps
- **Win %**: Win rate percentage
- **Maps W/D/L**: Maps won/drawn/lost (winning both games, split, or losing both)
- **Exterm**: Number of wins by extermination (destroying all enemy rat kings)
- **Points**: Number of wins by points (having more points at game end)
- **Time**: Time taken to test this value
- **Status**: Baseline value, best value, or early stop indicator

## How It Works

1. **Baseline**: Creates an unchanged copy of your bot
2. **For each constant**:
   - Tests each value from the config file
   - Runs matches on all maps (or 12 in mini mode)
   - Tests both player orders (2 games per map)
   - Early stops if a value loses both ways on 2+ maps
   - Records detailed statistics
3. **Results**: Identifies best value for each constant
4. **Recommendations**: Shows which constants to change

## Early Stopping Logic

Early stopping happens when testing a specific value if:
- The new bot loses **both** games (normal and reversed) on a map
- This happens on **N or more** maps (default N=2)

This saves time on clearly inferior values while still allowing full testing of promising values.

## Tips

- Start with `--mini` for faster iteration
- Use `--constant CONSTANT_NAME` to test just one constant
- Combine `--mini --constant` for very fast iteration on a single value
- Run full test on promising changes
- Test one constant at a time (script enforces this)
- Use a range of values that includes your current value
- Check the results file during the run to see progress
- Review the final recommendations at the bottom of the file
- Keep the baseline player to compare multiple optimizations

## Example Workflow

1. Edit `constants_config.json` with constants to test
2. Run: `python scripts/optimize_constants.py v35_CatsLookinUntouchable --mini`
3. Review results in the terminal and .txt results file
4. For faster iteration on specific constants: `python scripts/optimize_constants.py v35_CatsLookinUntouchable --mini --constant MAX_RAT_SPAWNS`
5. Apply winning constants to your main bot
6. Run full test: `python scripts/optimize_constants.py v35_CatsLookinUntouchable`
7. Verify improvements with ABTest.py

## Time Estimates

- **Mini mode**: ~2-3 minutes per value (12 maps × 2 directions = 24 matches)
- **Full mode**: ~6-8 minutes per value (44 maps × 2 directions = 88 matches)
- With early stopping, bad values finish much faster
- 8 threads run matches in parallel for efficiency
